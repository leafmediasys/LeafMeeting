import { appState } from '../state/app-state.js';
import { eventBus } from '../state/event-bus.js';

/**
 * Manages audio/video input hardware, local MediaStreams, screen sharing,
 * and live audio level analysis (VU meter & active speaker detection).
 */
export class DeviceManager {
    constructor() {
        this.localStream = null;
        this.screenStream = null;
        this.audioDeviceId = null;
        this.videoDeviceId = null;
        this.audioContext = null;
        this.analyser = null;
        this.microphoneSource = null;
        this.analyserData = null;
        this.vuMeterCallback = null;
        this.vuMeterActive = false;
    }

    async enumerateDevices() {
        try {
            const devices = await navigator.mediaDevices.enumerateDevices();
            return {
                audioInputs: devices.filter(d => d.kind === 'audioinput'),
                audioOutputs: devices.filter(d => d.kind === 'audiooutput'),
                videoInputs: devices.filter(d => d.kind === 'videoinput')
            };
        } catch {
            return { audioInputs: [], audioOutputs: [], videoInputs: [] };
        }
    }

    async startLocalStream(audioDeviceId = null, videoDeviceId = null) {
        if (this.localStream) {
            this.stopLocalStream();
        }
        this.audioDeviceId = audioDeviceId;
        this.videoDeviceId = videoDeviceId;

        const constraints = {
            audio: {
                echoCancellation: { ideal: true },
                noiseSuppression: { ideal: true },
                autoGainControl: { ideal: true },
                ...(audioDeviceId ? { deviceId: { exact: audioDeviceId } } : {})
            },
            video: videoDeviceId ? { deviceId: { exact: videoDeviceId }, width: { ideal: 1280 }, height: { ideal: 720 } } : { width: { ideal: 1280 }, height: { ideal: 720 } }
        };

        try {
            this.localStream = await navigator.mediaDevices.getUserMedia(constraints);

            this.localStream.getAudioTracks().forEach(track => {
                track.enabled = !appState.localMedia.micMuted;
                track.onmute = () => eventBus.emit('LOCAL_AUDIO_TRACK_STATE', { trackId: track.id, muted: true });
                track.onunmute = () => eventBus.emit('LOCAL_AUDIO_TRACK_STATE', { trackId: track.id, muted: false });
                track.onended = () => eventBus.emit('LOCAL_AUDIO_TRACK_STATE', { trackId: track.id, stopped: true });
            });
            this.localStream.getVideoTracks().forEach(track => {
                track.enabled = !appState.localMedia.camOff;
                track.onmute = () => eventBus.emit('LOCAL_VIDEO_TRACK_STATE', { trackId: track.id, muted: true });
                track.onunmute = () => eventBus.emit('LOCAL_VIDEO_TRACK_STATE', { trackId: track.id, muted: false });
                track.onended = () => eventBus.emit('LOCAL_VIDEO_TRACK_STATE', { trackId: track.id, stopped: true });
            });

            this.setupAudioAnalysis(this.localStream);
            eventBus.emit('LOCAL_STREAM_READY', this.localStream);
            return this.localStream;
        } catch (err) {
            eventBus.emit('MEDIA_DEVICE_ERROR', err);
            throw err;
        }
    }

    stopLocalStream() {
        if (this.localStream) {
            this.localStream.getTracks().forEach(t => t.stop());
            this.localStream = null;
        }
        this.teardownAudioAnalysis();
    }

    toggleMic() {
        return this.setMicMuted(!appState.localMedia.micMuted);
    }

    async setMicMuted(muted) {
        const audioTracks = this.localStream?.getAudioTracks() || [];
        appState.localMedia.micMuted = Boolean(muted);

        if (muted) {
            audioTracks.forEach(track => track.stop());
            audioTracks.forEach(track => this.localStream?.removeTrack(track));
            this.teardownAudioAnalysis();
        } else if (this.localStream) {
            try {
                const stream = await navigator.mediaDevices.getUserMedia({
                    audio: {
                        echoCancellation: { ideal: true },
                        noiseSuppression: { ideal: true },
                        autoGainControl: { ideal: true },
                        ...(this.audioDeviceId ? { deviceId: { exact: this.audioDeviceId } } : {})
                    }
                });
                stream.getAudioTracks().forEach(track => {
                    track.onmute = () => eventBus.emit('LOCAL_AUDIO_TRACK_STATE', { trackId: track.id, muted: true });
                    track.onunmute = () => eventBus.emit('LOCAL_AUDIO_TRACK_STATE', { trackId: track.id, muted: false });
                    track.onended = () => eventBus.emit('LOCAL_AUDIO_TRACK_STATE', { trackId: track.id, stopped: true });
                    this.localStream.addTrack(track);
                    eventBus.emit('LOCAL_TRACK_REPLACED', { kind: 'audio', track });
                });
                this.setupAudioAnalysis(this.localStream);
                eventBus.emit('LOCAL_STREAM_READY', this.localStream);
            } catch (err) {
                appState.localMedia.micMuted = true;
                eventBus.emit('MEDIA_DEVICE_ERROR', err);
            }
        }

        eventBus.emit('LOCAL_MIC_TOGGLED', { micMuted: appState.localMedia.micMuted });
        return appState.localMedia.micMuted;
    }

    toggleCam() {
        return this.setCameraOff(!appState.localMedia.camOff);
    }

    async setCameraOff(camOff) {
        const videoTracks = this.localStream?.getVideoTracks() || [];
        appState.localMedia.camOff = Boolean(camOff);

        if (camOff) {
            videoTracks.forEach(track => track.stop());
            videoTracks.forEach(track => this.localStream?.removeTrack(track));
        } else if (this.localStream) {
            try {
                const stream = await navigator.mediaDevices.getUserMedia({
                    video: this.videoDeviceId
                        ? { deviceId: { exact: this.videoDeviceId }, width: { ideal: 1280 }, height: { ideal: 720 } }
                        : { width: { ideal: 1280 }, height: { ideal: 720 } }
                });
                stream.getVideoTracks().forEach(track => {
                    track.onmute = () => eventBus.emit('LOCAL_VIDEO_TRACK_STATE', { trackId: track.id, muted: true });
                    track.onunmute = () => eventBus.emit('LOCAL_VIDEO_TRACK_STATE', { trackId: track.id, muted: false });
                    track.onended = () => eventBus.emit('LOCAL_VIDEO_TRACK_STATE', { trackId: track.id, stopped: true });
                    this.localStream.addTrack(track);
                    eventBus.emit('LOCAL_TRACK_REPLACED', { kind: 'video', track });
                });
                eventBus.emit('LOCAL_STREAM_READY', this.localStream);
            } catch (err) {
                appState.localMedia.camOff = true;
                eventBus.emit('MEDIA_DEVICE_ERROR', err);
            }
        }

        eventBus.emit('LOCAL_CAM_TOGGLED', { camOff: appState.localMedia.camOff });
        return appState.localMedia.camOff;
    }

    async startScreenShare() {
        try {
            this.screenStream = await navigator.mediaDevices.getDisplayMedia({
                video: { cursor: 'always' },
                audio: {
                    echoCancellation: false,
                    noiseSuppression: false,
                    autoGainControl: false
                }
            });

            const screenVideoTrack = this.screenStream.getVideoTracks()[0];
            if (screenVideoTrack) {
                screenVideoTrack.onmute = () => eventBus.emit('LOCAL_SCREEN_TRACK_STATE', { kind: 'video', muted: true });
                screenVideoTrack.onunmute = () => eventBus.emit('LOCAL_SCREEN_TRACK_STATE', { kind: 'video', muted: false });
                screenVideoTrack.onended = () => {
                    eventBus.emit('LOCAL_SCREEN_TRACK_STATE', { kind: 'video', stopped: true });
                    this.stopScreenShare();
                };
            }
            this.screenStream.getAudioTracks().forEach(track => {
                track.onmute = () => eventBus.emit('LOCAL_SCREEN_TRACK_STATE', { kind: 'audio', muted: true });
                track.onunmute = () => eventBus.emit('LOCAL_SCREEN_TRACK_STATE', { kind: 'audio', muted: false });
                track.onended = () => eventBus.emit('LOCAL_SCREEN_TRACK_STATE', { kind: 'audio', stopped: true });
            });

            appState.localMedia.screenSharing = true;
            eventBus.emit('SCREEN_SHARE_STARTED', this.screenStream);
            return this.screenStream;
        } catch {
            return null;
        }
    }

    stopScreenShare() {
        if (this.screenStream) {
            this.screenStream.getTracks().forEach(t => t.stop());
            this.screenStream = null;
        }
        appState.localMedia.screenSharing = false;
        eventBus.emit('SCREEN_SHARE_STOPPED');
    }

    // -------------------------------------------------------------------------
    // Audio Level Meter (VU Meter) & Active Speaker Analysis
    // -------------------------------------------------------------------------

    setupAudioAnalysis(stream) {
        try {
            const AudioCtx = window.AudioContext || window.webkitAudioContext;
            if (!AudioCtx) return;

            this.audioContext = new AudioCtx();
            const audioTrack = stream.getAudioTracks()[0];
            if (!audioTrack) return;

            this.microphoneSource = this.audioContext.createMediaStreamSource(stream);
            this.analyser = this.audioContext.createAnalyser();
            this.analyser.fftSize = 256;
            this.microphoneSource.connect(this.analyser);
            this.analyserData = new Uint8Array(this.analyser.frequencyBinCount);

            this.startVuLoop();
        } catch {
        }
    }

    teardownAudioAnalysis() {
        this.vuMeterActive = false;
        if (this.microphoneSource) {
            this.microphoneSource.disconnect();
            this.microphoneSource = null;
        }
        if (this.audioContext && this.audioContext.state !== 'closed') {
            this.audioContext.close();
            this.audioContext = null;
        }
        this.analyser = null;
    }

    startVuLoop() {
        this.vuMeterActive = true;
        const tick = () => {
            if (!this.vuMeterActive || !this.analyser) return;

            this.analyser.getByteFrequencyData(this.analyserData);
            let sum = 0;
            for (let i = 0; i < this.analyserData.length; i++) {
                sum += this.analyserData[i];
            }
            const average = sum / this.analyserData.length;
            const normalizedLevel = Math.min(100, Math.round((average / 128) * 100));

            if (this.vuMeterCallback) {
                this.vuMeterCallback(normalizedLevel);
            }

            // Local active speaker threshold
            if (normalizedLevel > 20 && !appState.localMedia.micMuted) {
                eventBus.emit('LOCAL_ACTIVE_SPEAKER', { level: normalizedLevel });
            }

            requestAnimationFrame(tick);
        };
        requestAnimationFrame(tick);
    }

    onAudioLevel(callback) {
        this.vuMeterCallback = callback;
    }
}

export const deviceManager = new DeviceManager();
