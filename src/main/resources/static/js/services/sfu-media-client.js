import { eventBus } from '../state/event-bus.js';

/**
 * WebRTC Media Client communicating with the custom Java SFU Node.
 * Handles peer registration, send/receive WebRTC transports, SDP offer/answer exchanges,
 * and remote participant stream subscriptions without audio loopback.
 */
export class SfuMediaClient {
    constructor() {
        this.sfuEndpoint = null;
        this.sfuRoomId = null;
        this.peerId = null;

        this.sendPc = null;
        this.recvPc = null;
        this.screenPc = null;
        this.recvConnections = new Map(); // transportId -> { pc, producerIds }
        this.screenStream = null;
        this.sendTransportId = null;
        this.recvTransportId = null;
        this.recvTransportIds = new Set();
        this.screenTransportId = null;

        this.remoteStreams = new Map(); // peerId -> MediaStream
        this.remoteAudioStreams = new Map(); // peerId -> audio-only MediaStream
        this.audioElements = new Map(); // peerId -> HTMLAudioElement
        this.blockedAudioPeers = new Set();
        this.producerPeers = new Map(); // producerId -> { peerId, source }
        this.producerTracks = new Map(); // producerId -> { peerId, source, track }
        this.subscribedProducerIds = new Set();
        this.departedPeerIds = new Set();
        this.myProducerIds = new Set();
        this.remoteVideoStatsTimers = new Map();
        this.remoteVideoPreviousStats = new Map();
        this.pollTimer = null;
        this.isSubscribing = false;
        this.reconnectTimer = null;
        this.localStream = null;

        eventBus.on('UNLOCK_REMOTE_AUDIO', () => this.resumeRemoteAudio());
        eventBus.on('LOCAL_TRACK_REPLACED', async ({ kind, track }) => {
            await this.replaceLocalTrack(kind, track);
        });
    }

    async replaceLocalTrack(kind, track) {
        if (!this.sendPc) return;
        let sender = this.sendPc.getSenders().find(candidate => candidate.track?.kind === kind);
        if (!sender) {
            const senders = this.sendPc.getSenders();
            const senderIndex = kind === 'audio' ? 0 : 1;
            sender = senders[senderIndex] || null;
        }
        if (sender) {
            await sender.replaceTrack(track);
        } else {
            await this.publishLocalStream(this.localStream);
        }
    }

    async connect(sfuEndpoint, sfuRoomId, peerId, localStream) {
        // Prefer same-origin reverse proxy /api/v1/sfu so the browser reuses the trusted
        // HTTPS connection of the Meet app, eliminating untrusted cert errors and CORS on mobile/desktop.
        this.sfuEndpoint = `${window.location.origin}/api/v1/sfu`;
        this.sfuRoomId = sfuRoomId;
        this.peerId = String(peerId);
        this.localStream = localStream;


        try {
            // 1. Ensure peer is registered in the SFU room (idempotent PUT)
            const joinResponse = await fetch(`${this.sfuEndpoint}/api/v1/rooms/${this.sfuRoomId}/peers/${this.peerId}`, {
                method: 'PUT'
            });
            if (!joinResponse.ok) {
                throw new Error(`SFU peer registration failed (${joinResponse.status}): ${await joinResponse.text()}`);
            }

            // 2. Establish publishing (send) transport if local media is present
            if (localStream) {
                await this.publishLocalStream(localStream);
            }

            // 3. Discover remote producers and subscribe
            await this.subscribeToRemoteProducers();

            // 4. Start periodic discovery of new producers joining the room
            this.startProducerPolling();

            eventBus.emit('SFU_CONNECTED', { roomId: sfuRoomId, peerId: this.peerId });
        } catch (err) {
            eventBus.emit('SFU_ERROR', err);
            throw err;
        }
    }

    async publishLocalStream(localStream) {
        const config = {
            iceServers: [{ urls: 'stun:stun.l.google.com:19302' }]
        };

        if (this.sendPc) {
            this.sendPc.close();
        }
        this.sendPc = new RTCPeerConnection(config);
        const sendPc = this.sendPc;
        this.watchConnectionState(sendPc, 'publisher');

        // Add local tracks to peer connection
        localStream.getTracks().forEach(track => {
            sendPc.addTrack(track, localStream);
        });

        // Create SDP Offer
        const offer = await sendPc.createOffer();
        await sendPc.setLocalDescription(offer);

        // Wait for ICE gathering to complete before posting offer
        await this.waitForIceGathering(sendPc);

        // Send offer to SFU with direction 'send'
        const resp = await fetch(`${this.sfuEndpoint}/api/v1/rooms/${this.sfuRoomId}/peers/${this.peerId}/webrtc-transports`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({
                direction: 'send',
                sdp: sendPc.localDescription.sdp,
                source: 'camera'
            })
        });

        if (!resp.ok) {
            const errText = await resp.text();
            throw new Error(`SFU publish rejected (${resp.status}): ${errText}`);
        }

        const data = await resp.json();
        this.sendTransportId = data.transportId;

        // Track our own producer IDs so we NEVER subscribe to them (prevents self audio loopback)
        if (data.producers && Array.isArray(data.producers)) {
            data.producers.forEach(p => {
                const pid = p.producerId || p.id;
                if (pid) {
                    this.myProducerIds.add(String(pid).toLowerCase());
                }
            });
        }

        // Set SFU SDP Answer
        const answerSdp = data.answerSdp || data.sdp;
        await sendPc.setRemoteDescription(new RTCSessionDescription({
            type: 'answer',
            sdp: answerSdp
        }));

    }

    async publishScreenShare(screenStream) {
        if (!screenStream || this.screenPc) {
            return;
        }

        const videoTrack = screenStream.getVideoTracks().find(track =>
            track.readyState === 'live');
        if (!videoTrack) {
            throw new Error('Screen capture did not provide a live video track');
        }
        this.screenStream = screenStream;
        videoTrack.contentHint = 'detail';

        this.screenPc = new RTCPeerConnection({
            iceServers: [{ urls: 'stun:stun.l.google.com:19302' }]
        });
        this.watchConnectionState(this.screenPc, 'screen publisher');

        try {
            const screenVideoStream = new MediaStream([videoTrack]);
            this.screenPc.addTrack(videoTrack, screenVideoStream);
            screenStream.getAudioTracks().filter(track => track.readyState === 'live')
                .forEach(track => this.screenPc.addTrack(track, new MediaStream([track])));
            const offer = await this.screenPc.createOffer();
            await this.screenPc.setLocalDescription(offer);
            await this.waitForIceGathering(this.screenPc);

            const resp = await fetch(`${this.sfuEndpoint}/api/v1/rooms/${this.sfuRoomId}/peers/${this.peerId}/webrtc-transports`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ direction: 'send', sdp: this.screenPc.localDescription.sdp, source: 'screen' })
            });

            if (!resp.ok) {
                const errText = await resp.text();
                throw new Error(`SFU screen share rejected (${resp.status}): ${errText}`);
            }

            const data = await resp.json();
            this.screenTransportId = data.transportId || null;
            const screenVideoProducer = (data.producers || []).find(producer =>
                producer.kind === 'video' && producer.source === 'screen');
            if (!screenVideoProducer) {
                throw new Error('SFU did not register a screen video producer');
            }
            await this.screenPc.setRemoteDescription(new RTCSessionDescription({
                type: 'answer',
                sdp: data.answerSdp || data.sdp
            }));

            if (data.producers && Array.isArray(data.producers)) {
                data.producers.forEach(producer => {
                    const producerId = String(producer.producerId || producer.id || '').toLowerCase();
                    if (producerId) this.myProducerIds.add(producerId);
                });
            }
        } catch (error) {
            try {
                await this.stopScreenShare();
            } catch {}
            throw error;
        }
    }

    async stopScreenShare() {
        const transportId = this.screenTransportId;
        if (this.screenPc) {
            this.screenPc.close();
            this.screenPc = null;
        }
        this.screenTransportId = null;
        this.screenStream = null;

        if (transportId) {
            const response = await fetch(`${this.sfuEndpoint}/api/v1/rooms/${this.sfuRoomId}/peers/${this.peerId}/webrtc-transports/${transportId}`, {
                method: 'DELETE'
            });
            if (!response.ok) {
                throw new Error(`SFU screen-share cleanup failed (${response.status}): ${await response.text()}`);
            }
        }
    }

    async subscribeToRemoteProducers() {
        if (this.isSubscribing) return;
        this.isSubscribing = true;
        let pendingRecvPc = null;
        let pendingTransportId = null;
        let pendingProducerIds = [];

        try {
            const resp = await fetch(`${this.sfuEndpoint}/api/v1/rooms/${this.sfuRoomId}/webrtc-producers`);
            if (!resp.ok) {
                throw new Error(`SFU producer discovery failed (${resp.status}): ${await resp.text()}`);
            }

            const producers = await resp.json();
            const myPeerIdLower = String(this.peerId || '').toLowerCase();
            const remoteProducers = (producers || []).filter(p => {
                const prodId = String(p.producerId || p.id || '').toLowerCase();
                const prodPeerId = String(p.peerId || '').toLowerCase();
                if (this.myProducerIds.has(prodId)) return false;
                if (prodPeerId && prodPeerId === myPeerIdLower) return false;
                if (prodPeerId && this.departedPeerIds.has(prodPeerId)) return false;
                return p.active !== false;
            });

            const activeProducerIds = new Set();
            const newProducers = [];
            remoteProducers.forEach(producer => {
                const producerId = String(producer.producerId || producer.id || '').toLowerCase();
                if (!producerId) return;
                activeProducerIds.add(producerId);
                this.producerPeers.set(producerId, {
                    peerId: String(producer.peerId || ''),
                    source: producer.source || 'camera'
                });
                if (!this.subscribedProducerIds.has(producerId)) {
                    newProducers.push({ ...producer, _normalizedId: producerId });
                }
            });

            for (const producerId of this.subscribedProducerIds) {
                if (!activeProducerIds.has(producerId)) {
                    this.removeRemoteProducer(producerId);
                    this.subscribedProducerIds.delete(producerId);
                    this.producerPeers.delete(producerId);
                    this.recvConnections.forEach(connection => connection.producerIds.delete(producerId));
                }
            }
            this.closeEmptyReceiveConnections();

            if (newProducers.length === 0) return;

            const recvPc = new RTCPeerConnection({
                iceServers: [{ urls: 'stun:stun.l.google.com:19302' }]
            });
            pendingRecvPc = recvPc;
            this.watchConnectionState(recvPc, 'subscriber');
            const producerByTransceiver = new Map();
            const producerByMid = new Map();

            recvPc.ontrack = (event) => {
                if (recvPc.signalingState === 'closed') return;

                let matchedProducer = event.transceiver
                    ? producerByTransceiver.get(event.transceiver)
                        || producerByMid.get(event.transceiver.mid)
                        || event.transceiver._producer
                    : null;
                if (!matchedProducer) {
                    const transceivers = recvPc.getTransceivers();
                    const matchedIdx = transceivers.indexOf(event.transceiver);
                    if (matchedIdx >= 0 && matchedIdx < newProducers.length) {
                        matchedProducer = newProducers[matchedIdx];
                    }
                }

                const peerId = matchedProducer ? String(matchedProducer.peerId || '') : ('remote-' + (event.track.id || Math.random().toString(36).substring(2, 6)));
                // Critical loopback guard: NEVER emit or process our own tracks
                if (!peerId || peerId.toLowerCase() === myPeerIdLower) {
                    return;
                }

                let peerStream = this.remoteStreams.get(peerId);
                if (!peerStream) {
                    peerStream = new MediaStream();
                    this.remoteStreams.set(peerId, peerStream);
                }

                const isScreenVideo = matchedProducer?.source === 'screen'
                    && event.track.kind === 'video';
                if (!isScreenVideo && !peerStream.getTracks().some(t => t.id === event.track.id)) {
                    peerStream.addTrack(event.track);
                }
                const producerId = matchedProducer?._normalizedId;
                if (producerId) {
                    this.producerTracks.set(producerId, {
                        peerId,
                        source: matchedProducer.source || 'camera',
                        track: event.track
                    });
                }

                if (event.track.kind === 'audio') {
                    let audioStream = this.remoteAudioStreams.get(peerId);
                    if (!audioStream) {
                        audioStream = new MediaStream();
                        this.remoteAudioStreams.set(peerId, audioStream);
                    }
                    if (!audioStream.getAudioTracks().some(track => track.id === event.track.id)) {
                        audioStream.addTrack(event.track);
                    }

                    let audioElement = this.audioElements.get(peerId);
                    if (!audioElement) {
                        audioElement = document.createElement('audio');
                        audioElement.autoplay = true;
                        audioElement.playsInline = true;
                        audioElement.setAttribute('playsinline', '');
                        audioElement.setAttribute('autoplay', '');
                        audioElement.defaultMuted = false;
                        audioElement.muted = false;
                        audioElement.volume = 1;
                        audioElement.dataset.sfuRemoteAudio = 'true';
                        audioElement.dataset.peerId = peerId;
                        audioElement.style.display = 'none';
                        document.body.appendChild(audioElement);
                        this.audioElements.set(peerId, audioElement);
                    }
                    if (audioElement.srcObject !== audioStream) {
                        audioElement.srcObject = audioStream;
                    }
                    this.playRemoteAudio(peerId, audioElement);

                    event.track.onmute = () => {
                        if (recvPc.signalingState !== 'closed') {
                            eventBus.emit('REMOTE_AUDIO_MUTED', { peerId, muted: true });
                        }
                    };
                    event.track.onunmute = () => {
                        if (recvPc.signalingState === 'closed') return;
                        eventBus.emit('REMOTE_AUDIO_MUTED', { peerId, muted: false });
                        this.playRemoteAudio(peerId, audioElement);
                    };
                    event.track.onended = () => {
                        if (producerId) this.removeRemoteProducer(producerId);
                    };
                }

                // Notify video grid when remote video track is muted/ended
                if (isScreenVideo) {
                    const screenStream = new MediaStream([event.track]);
                    eventBus.emit('REMOTE_SCREEN_STREAM_RECEIVED', { peerId, stream: screenStream, track: event.track });

                    event.track.onended = () => {
                        if (recvPc.signalingState === 'closed') return;
                        eventBus.emit('REMOTE_SCREEN_STOPPED', { peerId });
                        if (producerId) this.producerTracks.delete(producerId);
                    };
                }

                if (matchedProducer?.source !== 'screen' && event.track.kind === 'video') {
                    event.track.onmute = () => {
                        if (recvPc.signalingState !== 'closed') {
                            eventBus.emit('REMOTE_VIDEO_MUTED', { peerId, muted: true });
                        }
                    };
                    event.track.onunmute = () => {
                        if (recvPc.signalingState !== 'closed') {
                            eventBus.emit('REMOTE_VIDEO_MUTED', { peerId, muted: false });
                        }
                    };
                    event.track.onended = () => {
                        if (producerId) this.removeRemoteProducer(producerId);
                    };
                }

                if (matchedProducer?.source !== 'screen' || event.track.kind !== 'video') {
                    eventBus.emit('REMOTE_STREAM_RECEIVED', {
                        peerId,
                        stream: peerStream,
                        track: event.track
                    });
                }

            };

            const producerIds = [];
            for (const prod of newProducers) {
                producerIds.push(prod.producerId || prod.id);
                pendingProducerIds.push(prod._normalizedId);
                const kind = (prod.kind || 'video').toLowerCase();
                const tc = recvPc.addTransceiver(kind, { direction: 'recvonly' });
                tc._producer = prod;
                producerByTransceiver.set(tc, prod);
            }

            const offer = await recvPc.createOffer();
            await recvPc.setLocalDescription(offer);
            recvPc.getTransceivers().forEach(transceiver => {
                const producer = producerByTransceiver.get(transceiver);
                if (producer && transceiver.mid) {
                    producerByMid.set(transceiver.mid, producer);
                }
            });
            await this.waitForIceGathering(recvPc);

            const recvResp = await fetch(`${this.sfuEndpoint}/api/v1/rooms/${this.sfuRoomId}/peers/${this.peerId}/webrtc-transports`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    direction: 'receive',
                    sdp: recvPc.localDescription.sdp,
                    producerIds: producerIds
                })
            });

            if (!recvResp.ok) {
                const errText = await recvResp.text();
                throw new Error(`SFU subscribe rejected (${recvResp.status}): ${errText}`);
            }

            const recvData = await recvResp.json();
            this.recvTransportId = recvData.transportId;
            pendingTransportId = recvData.transportId;
            this.recvTransportIds.add(recvData.transportId);
            this.recvConnections.set(recvData.transportId, {
                pc: recvPc,
                producerIds: new Set(newProducers.map(producer => producer._normalizedId))
            });
            pendingProducerIds.forEach(producerId => this.subscribedProducerIds.add(producerId));
            this.recvPc = recvPc;

            const answerSdp = recvData.answerSdp || recvData.sdp;
            await recvPc.setRemoteDescription(new RTCSessionDescription({
                type: 'answer',
                sdp: answerSdp
            }));

        } catch (err) {
            if (pendingRecvPc) {
                pendingRecvPc.close();
                if (pendingTransportId) {
                    this.recvConnections.delete(pendingTransportId);
                    this.recvTransportIds.delete(pendingTransportId);
                    this.subscribedProducerIds.forEach(producerId => {
                        if (pendingProducerIds.includes(producerId)) {
                            this.subscribedProducerIds.delete(producerId);
                        }
                    });
                    fetch(`${this.sfuEndpoint}/api/v1/rooms/${this.sfuRoomId}/peers/${this.peerId}/webrtc-transports/${pendingTransportId}`, {
                        method: 'DELETE'
                    }).catch(() => {});
                }
            }
            eventBus.emit('SFU_ERROR', err);
            throw err;
        } finally {
            this.isSubscribing = false;
        }
    }

    removeRemoteProducer(producerId, emitUpdates = true) {
        const producer = this.producerTracks.get(producerId);
        if (!producer) return;
        const { peerId, source, track } = producer;
        const stream = this.remoteStreams.get(peerId);
        stream?.removeTrack(track);
        this.remoteAudioStreams.get(peerId)?.removeTrack(track);
        track.stop();
        this.producerTracks.delete(producerId);

        if (source === 'screen' && track.kind === 'video') {
            if (emitUpdates) eventBus.emit('REMOTE_SCREEN_STOPPED', { peerId });
            return;
        }
        if (track.kind === 'audio') {
            const audioStream = this.remoteAudioStreams.get(peerId);
            if (!audioStream?.getAudioTracks().length) {
                const audioElement = this.audioElements.get(peerId);
                if (audioElement) {
                    audioElement.pause();
                    audioElement.srcObject = null;
                    audioElement.remove();
                    this.audioElements.delete(peerId);
                }
                this.remoteAudioStreams.delete(peerId);
                this.blockedAudioPeers.delete(peerId);
            }
            if (emitUpdates) eventBus.emit('REMOTE_AUDIO_MUTED', { peerId, muted: true });
        } else if (track.kind === 'video') {
            if (emitUpdates) eventBus.emit('REMOTE_VIDEO_MUTED', { peerId, muted: true });
        }
        if (stream && emitUpdates) {
            eventBus.emit('REMOTE_STREAM_RECEIVED', { peerId, stream, track });
        }
    }

    closeEmptyReceiveConnections() {
        for (const [transportId, connection] of this.recvConnections) {
            if (connection.producerIds.size > 0) continue;
            connection.pc.close();
            this.recvConnections.delete(transportId);
            this.recvTransportIds.delete(transportId);
            if (this.recvPc === connection.pc) {
                this.recvPc = this.recvConnections.values().next().value?.pc || null;
            }
            fetch(`${this.sfuEndpoint}/api/v1/rooms/${this.sfuRoomId}/peers/${this.peerId}/webrtc-transports/${transportId}`, {
                method: 'DELETE'
            }).catch(() => {});
        }
    }

    allowRemotePeer(peerId) {
        this.departedPeerIds.delete(String(peerId).toLowerCase());
    }

    removeRemotePeer(peerId) {
        const cleanId = String(peerId).toLowerCase();
        this.departedPeerIds.add(cleanId);
        eventBus.emit('REMOTE_SCREEN_STOPPED', { peerId });

        const remoteStream = this.remoteStreams.get(peerId) || this.remoteStreams.get(cleanId);
        for (const [producerId, producer] of this.producerTracks) {
            if (String(producer.peerId).toLowerCase() === cleanId) {
                this.removeRemoteProducer(producerId, false);
            }
        }
        this.remoteStreams.delete(peerId);
        this.remoteStreams.delete(cleanId);
        this.remoteAudioStreams.delete(peerId);
        this.remoteAudioStreams.delete(cleanId);
        for (const [producerId, producer] of this.producerPeers) {
            if (String(producer.peerId).toLowerCase() === cleanId) {
                this.producerPeers.delete(producerId);
                this.subscribedProducerIds.delete(producerId);
                this.recvConnections.forEach(connection => connection.producerIds.delete(producerId));
            }
        }
        this.closeEmptyReceiveConnections();

        for (const [audioPeerId, audioElement] of this.audioElements) {
            if (String(audioPeerId).toLowerCase() !== cleanId) continue;
            audioElement.pause();
            audioElement.srcObject = null;
            audioElement.remove();
            this.audioElements.delete(audioPeerId);
            this.blockedAudioPeers.delete(audioPeerId);
        }
        if (this.blockedAudioPeers.size === 0) {
            eventBus.emit('REMOTE_AUDIO_PLAYBACK_READY');
        }
    }

    playRemoteAudio(peerId, audioElement) {
        audioElement.play().then(() => {
            this.blockedAudioPeers.delete(peerId);
            if (this.blockedAudioPeers.size === 0) {
                eventBus.emit('REMOTE_AUDIO_PLAYBACK_READY');
            }
        }).catch(error => {
            this.blockedAudioPeers.add(peerId);
            eventBus.emit('REMOTE_AUDIO_PLAYBACK_BLOCKED', {
                peerId,
                errorName: error.name,
                errorMessage: error.message
            });
        });
    }

    logLocalVideoNegotiation(sendPc, answerSdp) {
        const section = answerSdp.split(/^m=/m).find(media => media.startsWith('video '));
        const mediaLine = section?.split(/\r?\n/, 1)[0] || 'missing';
        const answerDirection = section?.match(/^a=(sendonly|recvonly|sendrecv|inactive)$/m)?.[1]
            || 'session-default';
        const codecs = section
            ? [...section.matchAll(/^a=rtpmap:(\d+)\s+([^\r\n]+)/gm)]
                .map(([, payloadType, codec]) => `${payloadType} ${codec}`)
            : [];
        sendPc.getTransceivers().forEach(transceiver => {
            if (transceiver.sender.track?.kind !== 'video') return;
        });
    }

    async logLocalVideoStats(sendPc, sender, track) {
        if (sendPc.signalingState === 'closed') return;
        try {
            const stats = await sender.getStats();
            const reports = [...stats.values()];
            const codecsById = new Map(reports
                .filter(report => report.type === 'codec')
                .map(report => [report.id, `${report.mimeType || 'unknown'}${report.sdpFmtpLine ? ` (${report.sdpFmtpLine})` : ''}`]));
            const outbound = [...stats.values()]
                .filter(report => report.type === 'outbound-rtp'
                    && (report.kind === 'video' || report.mediaType === 'video'))
                .map(report => ({
                    ssrc: report.ssrc,
                    codec: codecsById.get(report.codecId) || null,
                    packetsSent: report.packetsSent ?? 0,
                    framesEncoded: report.framesEncoded ?? 0,
                    framesDropped: report.framesDropped ?? 0,
                    keyFramesEncoded: report.keyFramesEncoded ?? 0,
                    bytesSent: report.bytesSent ?? 0,
                    totalEncodeTime: report.totalEncodeTime ?? null,
                    qualityLimitationReason: report.qualityLimitationReason ?? null,
                    encoderImplementation: report.encoderImplementation ?? null
                }));
            const source = reports.find(report =>
                report.type === 'media-source' && report.kind === 'video');
            const transceiver = sendPc.getTransceivers().find(candidate => candidate.sender === sender);
            const parameters = sender.getParameters();
            const encoding = parameters.encodings?.map(item => ({
                active: item.active ?? true,
                maxBitrate: item.maxBitrate ?? null,
                maxFramerate: item.maxFramerate ?? null
            })) || [];
        } catch (error) {
        }
    }

    logRemoteAudioStats(recvPc, peerId, track, audioElement) {
        window.setTimeout(async () => {
            if (recvPc.signalingState === 'closed' || this.audioElements.get(peerId) !== audioElement) {
                return;
            }
            try {
                const stats = await recvPc.getStats(track);
                const audioStats = Array.from(stats.values())
                    .filter(stat => stat.type === 'inbound-rtp' && stat.kind === 'audio')
                    .map(stat => ({
                        bytesReceived: stat.bytesReceived,
                        packetsReceived: stat.packetsReceived,
                        packetsLost: stat.packetsLost,
                        audioLevel: stat.audioLevel,
                        totalAudioEnergy: stat.totalAudioEnergy
                    }));
            } catch (error) {
            }
        }, 2000);
    }

    logRemoteVideoStats(recvPc, peerId, track, producer) {
        this.clearRemoteVideoStats(track.id);
        const timer = { timeoutId: null };
        this.remoteVideoStatsTimers.set(track.id, timer);

        const readStats = async () => {
            if (this.remoteVideoStatsTimers.get(track.id) !== timer) return;
            if (recvPc.signalingState === 'closed' || track.readyState === 'ended') {
                this.clearRemoteVideoStats(track.id);
                return;
            }
            try {
                const stats = await recvPc.getStats(track);
                const reports = Array.from(stats.values());
                const transceiver = recvPc.getTransceivers().find(
                    candidate => candidate.receiver.track.id === track.id);
                const negotiatedCodecs = transceiver?.receiver.getParameters().codecs || [];
                const codecsById = new Map(reports
                    .filter(report => report.type === 'codec')
                    .map(report => [report.id, {
                        mimeType: report.mimeType,
                        payloadType: report.payloadType,
                        sdpFmtpLine: report.sdpFmtpLine ?? null
                    }]));
                const inboundVideo = reports
                    .filter(stat => stat.type === 'inbound-rtp'
                        && (stat.kind === 'video' || stat.mediaType === 'video'))
                    .map(stat => {
                        const codec = codecsById.get(stat.codecId)
                            || negotiatedCodecs.find(candidate =>
                                candidate.payloadType === stat.payloadType);
                        const previous = this.remoteVideoPreviousStats.get(track.id);
                        const now = performance.now();
                        const elapsedSeconds = previous ? (now - previous.timestamp) / 1000 : 0;
                        const delta = previous && elapsedSeconds > 0 ? {
                            bytesReceived: Math.max(0, (stat.bytesReceived ?? 0) - previous.bytesReceived),
                            packetsReceived: Math.max(0, (stat.packetsReceived ?? 0) - previous.packetsReceived),
                            framesReceived: Math.max(0, (stat.framesReceived ?? 0) - previous.framesReceived),
                            framesDecoded: Math.max(0, (stat.framesDecoded ?? 0) - previous.framesDecoded),
                            framesDropped: Math.max(0, (stat.framesDropped ?? 0) - previous.framesDropped)
                        } : null;
                        this.remoteVideoPreviousStats.set(track.id, {
                            timestamp: now,
                            bytesReceived: stat.bytesReceived ?? 0,
                            packetsReceived: stat.packetsReceived ?? 0,
                            framesReceived: stat.framesReceived ?? 0,
                            framesDecoded: stat.framesDecoded ?? 0,
                            framesDropped: stat.framesDropped ?? 0
                        });
                        return {
                            ssrc: stat.ssrc,
                            trackIdentifier: stat.trackIdentifier,
                            payloadType: stat.payloadType,
                            codec: codec ? {
                                mimeType: codec.mimeType,
                                payloadType: codec.payloadType,
                                sdpFmtpLine: codec.sdpFmtpLine ?? null
                            } : null,
                            bytesReceived: stat.bytesReceived ?? 0,
                            packetsReceived: stat.packetsReceived ?? 0,
                            packetsLost: stat.packetsLost ?? 0,
                            framesReceived: stat.framesReceived ?? 0,
                            framesDecoded: stat.framesDecoded ?? 0,
                            framesDropped: stat.framesDropped ?? 0,
                            keyFramesDecoded: stat.keyFramesDecoded ?? 0,
                            frameWidth: stat.frameWidth ?? null,
                            frameHeight: stat.frameHeight ?? null,
                            pliCount: stat.pliCount ?? 0,
                            firCount: stat.firCount ?? 0,
                            decoderImplementation: stat.decoderImplementation ?? null,
                            interval: delta ? {
                                seconds: Number(elapsedSeconds.toFixed(2)),
                                bytesReceived: delta.bytesReceived,
                                packetsReceived: delta.packetsReceived,
                                framesReceived: delta.framesReceived,
                                framesDecoded: delta.framesDecoded,
                                framesDropped: delta.framesDropped,
                                receiveKbps: Number((delta.bytesReceived * 8 / elapsedSeconds / 1000).toFixed(2)),
                                decodedFps: Number((delta.framesDecoded / elapsedSeconds).toFixed(2))
                            } : null
                        };
                    });
            } catch (error) {
            } finally {
                if (this.remoteVideoStatsTimers.get(track.id) === timer) {
                    timer.timeoutId = window.setTimeout(readStats, 3000);
                }
            }
        };

        timer.timeoutId = window.setTimeout(readStats, 2000);
        track.addEventListener('ended', () => this.clearRemoteVideoStats(track.id), { once: true });
    }

    clearRemoteVideoStats(trackId) {
        const timer = this.remoteVideoStatsTimers.get(trackId);
        if (timer) {
            window.clearTimeout(timer.timeoutId);
        }
        this.remoteVideoStatsTimers.delete(trackId);
        this.remoteVideoPreviousStats.delete(trackId);
    }

    clearAllRemoteVideoStats() {
        for (const trackId of this.remoteVideoStatsTimers.keys()) {
            this.clearRemoteVideoStats(trackId);
        }
    }

    logLocalAudioStats(sendPc, sender, track) {
        window.setTimeout(async () => {
            if (sendPc.signalingState === 'closed') {
                return;
            }
            try {
                const stats = await sender.getStats();
                const audioStats = Array.from(stats.values())
                    .filter(stat => stat.type === 'outbound-rtp' && stat.kind === 'audio')
                    .map(stat => ({
                        bytesSent: stat.bytesSent,
                        packetsSent: stat.packetsSent,
                        retransmittedPacketsSent: stat.retransmittedPacketsSent,
                        remoteId: stat.remoteId
                    }));
            } catch (error) {
            }
        }, 2000);
    }

    resumeRemoteAudio() {
        for (const [peerId, audioElement] of this.audioElements) {
            this.playRemoteAudio(peerId, audioElement);
        }
    }

    clearRemoteAudio() {
        this.audioElements.forEach(audioElement => {
            audioElement.pause();
            audioElement.srcObject = null;
            audioElement.remove();
        });
        this.audioElements.clear();
        this.remoteAudioStreams.clear();
        this.blockedAudioPeers.clear();
        eventBus.emit('REMOTE_AUDIO_PLAYBACK_READY');
        this.blockedAudioPeers.clear();
    }

    startProducerPolling() {
        this.stopProducerPolling();
        this.pollTimer = setInterval(() => {
            this.subscribeToRemoteProducers().catch(error => eventBus.emit('SFU_ERROR', error));
        }, 4000);
    }

    stopProducerPolling() {
        if (this.pollTimer) {
            clearInterval(this.pollTimer);
            this.pollTimer = null;
        }
    }

    watchConnectionState(pc, label) {
        const checkState = () => {
            const pcs = [
                this.sendPc,
                ...Array.from(this.recvConnections.values(), connection => connection.pc),
                this.screenPc
            ].filter(Boolean);
            const hasUnhealthyConnection = pcs.some(connection =>
                connection.connectionState === 'failed'
                    || connection.connectionState === 'disconnected'
                    || connection.iceConnectionState === 'failed'
                    || connection.iceConnectionState === 'disconnected');
            if (!hasUnhealthyConnection) {
                if (this.reconnectTimer) {
                    clearTimeout(this.reconnectTimer);
                    this.reconnectTimer = null;
                }
                return;
            }
            if (pc.connectionState === 'failed' || pc.iceConnectionState === 'failed') {
                this.requestReconnect(2000);
            } else if (pc.connectionState === 'disconnected' || pc.iceConnectionState === 'disconnected') {
                this.requestReconnect(5000);
            }
        };
        pc.onconnectionstatechange = checkState;
        pc.oniceconnectionstatechange = checkState;
    }

    requestReconnect(delay) {
        if (this.reconnectTimer) clearTimeout(this.reconnectTimer);
        this.reconnectTimer = setTimeout(() => {
            this.reconnectTimer = null;
            const pcs = [
                this.sendPc,
                ...Array.from(this.recvConnections.values(), connection => connection.pc),
                this.screenPc
            ];
            const failed = pcs.some(pc => pc
                && (pc.connectionState === 'failed' || pc.iceConnectionState === 'failed'
                    || pc.connectionState === 'disconnected' || pc.iceConnectionState === 'disconnected'));
            if (failed) eventBus.emit('SFU_RECONNECT_REQUESTED');
        }, delay);
    }

    async reconnect() {
        if (!this.sfuRoomId || !this.peerId || !this.localStream) {
            throw new Error('Cannot reconnect media before the SFU session is initialized');
        }
        const previousTransports = [
            this.sendTransportId,
            ...this.recvTransportIds,
            this.screenTransportId
        ].filter(Boolean);
        const screenStream = this.screenStream;

        this.stopProducerPolling();
        if (this.reconnectTimer) {
            clearTimeout(this.reconnectTimer);
            this.reconnectTimer = null;
        }
        [this.sendPc, ...Array.from(this.recvConnections.values(), connection => connection.pc), this.screenPc]
            .filter(Boolean)
            .forEach(pc => pc.close());
        this.sendPc = null;
        this.recvPc = null;
        this.recvConnections.clear();
        this.screenPc = null;
        this.sendTransportId = null;
        this.recvTransportId = null;
        this.recvTransportIds.clear();
        this.screenTransportId = null;
        this.remoteStreams.clear();
        this.subscribedProducerIds.clear();
        this.producerPeers.clear();
        this.producerTracks.clear();
        this.myProducerIds.clear();
        this.isSubscribing = false;
        this.clearRemoteAudio();

        await Promise.all(previousTransports.map(async transportId => {
            const response = await fetch(
                `${this.sfuEndpoint}/api/v1/rooms/${this.sfuRoomId}/peers/${this.peerId}/webrtc-transports/${transportId}`,
                { method: 'DELETE' }
            );
            if (!response.ok && response.status !== 404) {
                throw new Error(`Could not close stale SFU transport (${response.status}): ${await response.text()}`);
            }
        }));

        await this.connect(this.sfuEndpoint, this.sfuRoomId, this.peerId, this.localStream);
        if (screenStream?.getVideoTracks().some(track => track.readyState === 'live')) {
            await this.publishScreenShare(screenStream);
        }
    }

    waitForIceGathering(pc) {
        if (pc.iceGatheringState === 'complete') {
            return Promise.resolve();
        }
        return new Promise((resolve) => {
            const checkState = () => {
                if (pc.iceGatheringState === 'complete') {
                    pc.removeEventListener('icegatheringstatechange', checkState);
                    resolve();
                }
            };
            pc.addEventListener('icegatheringstatechange', checkState);
            setTimeout(() => {
                pc.removeEventListener('icegatheringstatechange', checkState);
                resolve();
            }, 2000);
        });
    }

    disconnect() {
        this.stopProducerPolling();
        if (this.reconnectTimer) {
            clearTimeout(this.reconnectTimer);
            this.reconnectTimer = null;
        }
        if (this.sendPc) {
            this.sendPc.close();
            this.sendPc = null;
        }
        this.recvConnections.forEach(connection => connection.pc.close());
        this.recvConnections.clear();
        this.recvPc = null;
        if (this.screenPc) {
            this.screenPc.close();
            this.screenPc = null;
        }
        this.screenStream = null;
        this.remoteStreams.clear();
        this.remoteAudioStreams.clear();
        this.subscribedProducerIds.clear();
        this.producerPeers.clear();
        this.producerTracks.clear();
        this.departedPeerIds.clear();
        this.myProducerIds.clear();
        this.isSubscribing = false;
        this.sendTransportId = null;
        this.recvTransportId = null;
        this.recvTransportIds.clear();
        this.screenTransportId = null;
        this.localStream = null;
        this.sfuEndpoint = null;
        this.sfuRoomId = null;
        this.peerId = null;
        this.audioElements.forEach(audioElement => {
            audioElement.pause();
            audioElement.srcObject = null;
            audioElement.remove();
        });
        this.audioElements.clear();
    }
}

export const sfuMediaClient = new SfuMediaClient();
