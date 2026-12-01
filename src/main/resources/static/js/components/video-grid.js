import { eventBus } from '../state/event-bus.js';
import { appState } from '../state/app-state.js';
import { participantDisplayName } from '../utils/participant-name.js';
import { meetingIcon } from '../utils/meeting-icons.js';

/**
 * Card-based participant grid with an optional shared-screen page.
 *
 * Key behaviours:
 *  - Local tile always uses a video-only stream (no self-audio loopback).
 *  - When a participant turns off their camera or stops producing, a profile
 *    card with avatar/initials and name is shown instead of a black screen.
 *  - Participant names are looked up from appState.participants (by peerId / userId).
 *  - Up to 4 cards per page; pagination bar appears when there are more than 4.
 */
export class VideoGridComponent {
    constructor(container) {
        this.container = container;
        // id -> { tileEl, videoEl, placeholderEl, overlayEl, labelText, isLocal, hasVideo }
        this.tiles = new Map();
        this.screenStreams = new Map();
        this.participantMediaStates = new Map();
        this.activeScreenPeerId = null;
        this.showingScreenPage = false;
        this.currentPage = 0;
        this.pageSize = 4;

        this.initStructure();
        this.setupSubscriptions();
    }

    initStructure() {
        this.container.innerHTML = `
            <div class="video-grid-wrapper" style="display: flex; flex-direction: column; width: 100%; height: 100%; min-height: 0; align-items: center; justify-content: center; position: relative;">
                <section id="screen-share-stage" class="screen-share-stage" style="display: none;" aria-label="Shared screen">
                    <video id="screen-share-video" autoplay playsinline muted></video>
                </section>
                <div id="audio-playback-notice" class="audio-playback-notice" style="display: none;" role="status">
                    Meeting audio is blocked by the browser.
                    <button id="btn-enable-meeting-audio" class="btn btn-primary btn-sm" type="button">Enable audio</button>
                </div>
                <div id="video-cards-grid" class="video-cards-grid" style="display: grid; gap: 1rem; width: 100%; height: 100%; align-content: center; justify-content: center;"></div>
                <div id="video-pagination-bar" class="video-pagination-bar" style="display: none; align-items: center; gap: 1rem; margin-top: 0.75rem; padding: 0.4rem 1rem; background: rgba(17, 24, 39, 0.85); border-radius: 9999px; backdrop-filter: blur(8px); border: 1px solid var(--border-color); z-index: 10;">
                    <button id="btn-grid-prev" class="btn btn-secondary btn-sm" style="padding: 0.25rem 0.6rem;">‹ Prev</button>
                    <span id="grid-page-text" style="font-size: 0.85rem; font-weight: 500; color: var(--text-primary); min-width: 90px; text-align: center;">Page 1 of 1</span>
                    <button id="btn-grid-next" class="btn btn-secondary btn-sm" style="padding: 0.25rem 0.6rem;">Next ›</button>
                </div>
            </div>
        `;

        this.gridEl = this.container.querySelector('#video-cards-grid');
        this.paginationBar = this.container.querySelector('#video-pagination-bar');
        this.btnPrev = this.container.querySelector('#btn-grid-prev');
        this.btnNext = this.container.querySelector('#btn-grid-next');
        this.pageText = this.container.querySelector('#grid-page-text');
        this.screenStage = this.container.querySelector('#screen-share-stage');
        this.screenVideo = this.container.querySelector('#screen-share-video');
        this.audioPlaybackNotice = this.container.querySelector('#audio-playback-notice');
        this.screenVideo.muted = true;
        this.screenVideo.defaultMuted = true;
        this.screenVideo.setAttribute('autoplay', '');
        this.screenVideo.setAttribute('playsinline', '');

        if (this.btnPrev) {
            this.btnPrev.onclick = () => {
                if (this.currentPage > 0) {
                    this.currentPage--;
                    this.updateView();
                }
            };
        }

        if (this.btnNext) {
            this.btnNext.onclick = () => {
                const participantPages = Math.max(1, Math.ceil(this.tiles.size / this.pageSize));
                const totalPages = participantPages + (this.screenStreams.size > 0 ? 1 : 0);
                if (this.currentPage < totalPages - 1) {
                    this.currentPage++;
                    this.updateView();
                }
            };
        }

        this.container.querySelector('#btn-enable-meeting-audio').onclick = () => {
            eventBus.emit('UNLOCK_REMOTE_AUDIO');
        };
    }

    setupSubscriptions() {
        eventBus.on('LOCAL_STREAM_READY', (stream) => {
            const name = (appState.currentUser && appState.currentUser.name) || 'You (Host)';
            // Use video-only stream for local tile to prevent self-audio loopback
            const videoOnly = new MediaStream(stream.getVideoTracks());
            this.addOrUpdateTile('local', videoOnly, name, true);
        });

        eventBus.on('REMOTE_SCREEN_STREAM_RECEIVED', ({ peerId, stream }) => {
            if (appState.currentUser && String(peerId).toLowerCase() === String(appState.currentUser.id).toLowerCase()) {
                return;
            }
            this.showScreenShare(peerId, stream, this._resolveParticipantName(peerId));
        });

        eventBus.on('REMOTE_SCREEN_STOPPED', ({ peerId }) => {
            this.removeScreenShare(peerId);
        });

        eventBus.on('SCREEN_SHARE_STARTED', (stream) => {
            const name = (appState.currentUser && appState.currentUser.name) || 'You';
            this.showScreenShare('local', stream, `${name} (You)`);
        });

        eventBus.on('SCREEN_SHARE_STOPPED', () => this.removeScreenShare('local'));

        eventBus.on('PARTICIPANT_ACTIVE', ({ peerId, participant }) => {
            if (!peerId || (appState.currentUser && String(peerId).toLowerCase() === String(appState.currentUser.id).toLowerCase())) {
                return;
            }
            if (participant) {
                appState.updateParticipant(participant);
            }
            const id = 'remote-' + peerId;
            if (!this.tiles.has(id)) {
                const name = this._participantDisplayName(participant);
                this.addOrUpdateTile(id, new MediaStream(), name, false);
            }
        });

        eventBus.on('REMOTE_STREAM_RECEIVED', ({ peerId, stream }) => {
            // Guard: never render local user as a remote participant card (prevents self audio and duplicate cards)
            if (appState.currentUser && String(peerId).toLowerCase() === String(appState.currentUser.id).toLowerCase()) {
                return;
            }

            const id = 'remote-' + peerId;
            let participantName = this._resolveParticipantName(peerId);

            // If name is not yet resolved, request participant list reload
            if (!participantName || participantName === 'Participant') {
                eventBus.emit('REQUEST_PARTICIPANTS_RELOAD');
            }

            this.addOrUpdateTile(id, stream, participantName, false);
        });

        eventBus.on('LOCAL_CAM_TOGGLED', ({ camOff }) => {
            const tile = this.tiles.get('local');
            if (tile) {
                this._setCameraState(tile, !camOff);
            }
        });
        eventBus.on('LOCAL_TRACK_REPLACED', ({ kind, track }) => {
            if (kind !== 'video') return;
            const tile = this.tiles.get('local');
            if (!tile) return;

            const oldStream = tile.videoEl.srcObject;
            if (oldStream) {
                oldStream.getVideoTracks().forEach(oldTrack => oldStream.removeTrack(oldTrack));
            }
            const nextStream = oldStream || new MediaStream();
            nextStream.addTrack(track);
            tile.videoEl.srcObject = nextStream;
            tile.videoEl.load();
            this._setCameraState(tile, true);
            this._playVideo(tile.videoEl);
        });
        eventBus.on('LOCAL_MIC_TOGGLED', ({ micMuted }) => {
            this._setAudioState(this.tiles.get('local'), micMuted);
        });

        eventBus.on('REMOTE_AUDIO_MUTED', ({ peerId, muted }) => {
            this._setAudioState(this._getParticipantTile(peerId), muted);
        });

        eventBus.on('LOCAL_ACTIVE_SPEAKER', () => {
            this.highlightSpeaker('local');
        });

        eventBus.on('PARTICIPANTS_UPDATED', () => {
            this.refreshParticipantLabels();
        });

        eventBus.on('REQUEST_PARTICIPANTS_RELOAD', () => {
            eventBus.emit('PARTICIPANTS_RELOAD_REQUESTED');
        });

        // When remote peer cam track ends/mutes, show profile placeholder
        eventBus.on('REMOTE_VIDEO_MUTED', ({ peerId }) => {
            const tile = this._getParticipantTile(peerId);
            if (tile) {
                this._renderCameraState(tile);
            }
        });

        eventBus.on('REMOTE_AUDIO_PLAYBACK_BLOCKED', () => {
            this.audioPlaybackNotice.style.display = 'flex';
        });

        eventBus.on('REMOTE_AUDIO_PLAYBACK_READY', () => {
            this.audioPlaybackNotice.style.display = 'none';
        });
    }

    showScreenShare(peerId, stream, labelText) {
        const videoTracks = stream.getVideoTracks();
        if (videoTracks.length === 0) {
            return;
        }
        const key = String(peerId);
        const videoOnlyStream = new MediaStream(videoTracks);
        this.screenStreams.set(key, { stream: videoOnlyStream, labelText });
        this.activeScreenPeerId = key;
        this.screenVideo.srcObject = videoOnlyStream;
        this._playVideo(this.screenVideo);
        this.currentPage = 0;
        this.updateView();
    }

    removeScreenShare(peerId) {
        const key = String(peerId);
        this.screenStreams.delete(key);
        if (this.activeScreenPeerId !== key) return;

        const nextEntry = Array.from(this.screenStreams.entries()).pop();
        if (nextEntry) {
            this.activeScreenPeerId = nextEntry[0];
            this.screenVideo.srcObject = nextEntry[1].stream;
        } else {
            this.activeScreenPeerId = null;
            this.screenVideo.srcObject = null;
        }
        this.updateView();
    }

    /**
     * Resolve a display name for a remote peer.
     * SFU peerId = user's UUID string; appState.participants is keyed by userId string.
     */
    _resolveParticipantName(peerId) {
         const cleanId = String(peerId).replace(/^remote-/, '');
         const participants = appState.participants || new Map();
         const p = participants.get(cleanId)
             || participants.get(cleanId.toLowerCase())
             || participants.get(String(peerId))
             || Array.from(participants.values()).find(participant =>
                String(participant.userId || '').toLowerCase() === cleanId.toLowerCase()
                || String(participant.id || '').toLowerCase() === cleanId.toLowerCase());
        if (p) {
            const name = this._participantDisplayName(p);
            if (name !== 'Participant') return name;
        }
        if (appState.currentUser
                && String(appState.currentUser.id).toLowerCase() === cleanId.toLowerCase()
                && appState.currentUser.name) {
            return appState.currentUser.name;
        }
        return 'Participant';
    }

    _participantDisplayName(participant) {
        return participantDisplayName(participant);
    }

    /**
     * Build the initials avatar HTML for a given name.
     */
    _buildAvatarHtml(labelText) {
        const initials = (labelText || 'U')
            .split(' ')
            .slice(0, 2)
            .map(w => w[0] || '')
            .join('')
            .toUpperCase() || 'U';
        return `
            <div class="avatar-lg" style="
                width:72px; height:72px; font-size:1.5rem; border-radius:50%;
                background: linear-gradient(135deg, var(--primary), #8b5cf6);
                color:white; display:flex; align-items:center; justify-content:center;
                font-weight:700; margin-bottom:0.5rem;">${initials}</div>
            <span style="color:var(--text-primary); font-size:0.9rem; font-weight:500;">${labelText || 'Participant'}</span>
        `;
    }

    addOrUpdateTile(id, stream, labelText, isLocal = false) {
        let tile = this.tiles.get(id);

        if (!tile) {
            const tileEl = document.createElement('div');
            tileEl.className = 'video-tile video-card';
            tileEl.id = `tile-${id}`;

            // Video element
            const videoEl = document.createElement('video');
            videoEl.autoplay = true;
            videoEl.playsInline = true;
            videoEl.setAttribute('autoplay', '');
            videoEl.setAttribute('playsinline', '');

            if (isLocal) {
                // Always mute local preview — no self-audio loopback
                videoEl.muted = true;
                videoEl.defaultMuted = true;
                videoEl.volume = 0;
                videoEl.setAttribute('muted', '');
            } else {
                // Remote audio is played by the dedicated audio element; mute the
                // video element so browser autoplay policies allow remote video.
                videoEl.muted = true;
                videoEl.defaultMuted = true;
                videoEl.volume = 0;
                videoEl.setAttribute('muted', '');
            }
            videoEl.addEventListener('playing', () => this._renderCameraState(tile));
            videoEl.addEventListener('loadeddata', () => this._renderCameraState(tile));
            videoEl.addEventListener('resize', () => this._renderCameraState(tile));

            // Profile placeholder (shown when cam is off or no video track)
            const placeholderEl = document.createElement('div');
            placeholderEl.className = 'video-placeholder';
            placeholderEl.innerHTML = this._buildAvatarHtml(labelText);
            placeholderEl.style.display = 'none';

            // Name/status overlay
            const overlayEl = document.createElement('div');
            overlayEl.className = 'tile-overlay';
            overlayEl.innerHTML = `
                <div class="participant-label">
                    <span class="label-name">${labelText}</span>
                </div>
                <div class="tile-status-icons">
                    <span class="status-icon muted-icon" style="display: none;">${meetingIcon('volumeOff')}</span>
                    <span class="status-icon hand-icon" style="display: none;">${meetingIcon('hand')}</span>
                </div>
            `;

            tileEl.appendChild(videoEl);
            tileEl.appendChild(placeholderEl);
            tileEl.appendChild(overlayEl);
            this.gridEl.appendChild(tileEl);

            tile = {
                tileEl,
                videoEl,
                placeholderEl,
                overlayEl,
                labelText,
                isLocal,
                hasVideo: false,
                cameraOn: false
            };
            this.tiles.set(id, tile);
        }

        // Update label if changed
        if (labelText && tile.labelText !== labelText) {
            tile.labelText = labelText;
            const nameSpan = tile.overlayEl.querySelector('.label-name');
            if (nameSpan) nameSpan.textContent = labelText;
            // Rebuild placeholder avatar with new name
            tile.placeholderEl.innerHTML = this._buildAvatarHtml(labelText);
        }

        if (stream) {
            if (tile.videoEl.srcObject !== stream) {
                tile.videoEl.srcObject = stream;
            }

            const peerId = isLocal ? null : id.startsWith('remote-') ? id.slice('remote-'.length) : null;
            const mediaState = peerId ? this.participantMediaStates.get(String(peerId).toLowerCase()) : null;
            this._setCameraState(tile, isLocal
                ? !appState.localMedia.camOff
                : mediaState?.stateReceived === true && mediaState.cameraOff === false);
            this._setAudioState(tile, isLocal
                ? appState.localMedia.micMuted
                : Boolean(mediaState?.microphoneMuted));
        }

        this.updateView();
        return tile;
    }

    _setCameraState(tile, isCameraOn) {
        if (!tile) return;
        tile.cameraOn = Boolean(isCameraOn);
        tile.videoEl.style.display = tile.cameraOn ? 'block' : 'none';
        if (!tile.cameraOn) {
            tile.videoEl.style.visibility = 'hidden';
            tile.placeholderEl.style.display = 'flex';
            tile.placeholderEl.innerHTML = this._buildAvatarHtml(tile.labelText);
            tile.hasVideo = false;
            return;
        }

        this._playVideo(tile.videoEl);
        this._renderCameraState(tile);
    }

    _renderCameraState(tile) {
        if (!tile || !tile.cameraOn) return;
        const tracks = tile.videoEl.srcObject?.getVideoTracks() || [];
        const hasActiveVideo = tracks.some(track =>
            track.enabled && track.readyState !== 'ended' && !track.muted);
        const hasDecodedFrame = tile.videoEl.readyState >= 2
            && tile.videoEl.videoWidth > 0
            && tile.videoEl.videoHeight > 0;
        const showVideo = hasActiveVideo && hasDecodedFrame;

        tile.videoEl.style.display = 'block';
        tile.videoEl.style.visibility = showVideo ? 'visible' : 'hidden';
        tile.placeholderEl.style.display = showVideo ? 'none' : 'flex';
        if (!showVideo) tile.placeholderEl.innerHTML = this._buildAvatarHtml(tile.labelText);
        tile.hasVideo = showVideo;
    }

    _playVideo(videoEl) {
        if (!videoEl.srcObject || !videoEl.paused) return;
        videoEl.play().catch(() => {});
    }

    // Legacy method name kept for compatibility
    updateCameraState(id, isCameraOn) {
        this._setCameraState(this.tiles.get(id), isCameraOn);
    }

    updateParticipantMediaState(peerId, state = {}) {
        if (!peerId) return;
        const key = String(peerId).toLowerCase();
        const current = this.participantMediaStates.get(key) || {};
        const next = { ...current, stateReceived: true };
        if (state.cameraOff !== undefined) next.cameraOff = Boolean(state.cameraOff);
        const microphoneMuted = state.microphoneMuted ?? state.micMuted ?? state.audioMuted;
        if (microphoneMuted !== undefined) next.microphoneMuted = Boolean(microphoneMuted);
        this.participantMediaStates.set(key, next);

        const tile = this._getParticipantTile(peerId);
        if (tile) {
            if (state.cameraOff !== undefined) this._setCameraState(tile, next.cameraOff === false);
            if (next.microphoneMuted !== undefined) this._setAudioState(tile, next.microphoneMuted);
        }
    }

    _getParticipantTile(peerId) {
        const targetId = String(peerId || '').toLowerCase();
        for (const [id, tile] of this.tiles) {
            if (id.startsWith('remote-') && id.slice('remote-'.length).toLowerCase() === targetId) {
                return tile;
            }
        }
        return null;
    }

    _setAudioState(tile, isMuted) {
        if (!tile) return;
        const mutedIcon = tile.overlayEl.querySelector('.muted-icon');
        if (mutedIcon) {
            mutedIcon.style.display = isMuted ? 'inline-flex' : 'none';
            mutedIcon.classList.toggle('muted', Boolean(isMuted));
        }
    }

    removeTile(id) {
        if (id.startsWith('remote-')) {
            this.participantMediaStates.delete(id.slice('remote-'.length).toLowerCase());
        }
        const tile = this.tiles.get(id);
        if (tile) {
            if (tile.videoEl.srcObject) {
                tile.videoEl.srcObject.getTracks().forEach(t => t.stop());
                tile.videoEl.srcObject = null;
            }
            tile.tileEl.remove();
            this.tiles.delete(id);
            this.updateView();
        }
    }

    highlightSpeaker(id) {
        const tile = this.tiles.get(id);
        if (!tile) return;

        tile.tileEl.classList.add('active-speaker');
        clearTimeout(tile.speakerTimeout);
        tile.speakerTimeout = setTimeout(() => {
            tile.tileEl.classList.remove('active-speaker');
        }, 1500);
    }

    refreshParticipantLabels() {
        this.tiles.forEach((tile, id) => {
            if (!tile.isLocal && (id.startsWith('remote-') || id.startsWith('screen-'))) {
                const peerId = id.replace('remote-', '').replace('screen-', '');
                const name = this._resolveParticipantName(peerId);
                if (name && name !== 'Participant' && tile.labelText !== name) {
                    tile.labelText = name;
                    const nameSpan = tile.overlayEl.querySelector('.label-name');
                    if (nameSpan) nameSpan.textContent = name;
                    // Also refresh placeholder avatar text
                    if (!tile.hasVideo) {
                        tile.placeholderEl.innerHTML = this._buildAvatarHtml(name);
                    }
                }
            }
        });
    }

    updateView() {
        const tileEntries = Array.from(this.tiles.entries());
        const participantPageCount = Math.max(1, Math.ceil(tileEntries.length / this.pageSize));
        const hasScreenPage = this.screenStreams.size > 0;
        const totalPages = participantPageCount + (hasScreenPage ? 1 : 0);

        if (this.currentPage >= totalPages) {
            this.currentPage = Math.max(0, totalPages - 1);
        }

        this.showingScreenPage = hasScreenPage && this.currentPage === 0;
        this.screenStage.style.display = this.showingScreenPage ? 'flex' : 'none';
        this.gridEl.style.display = this.showingScreenPage ? 'none' : 'grid';

        const participantPage = this.currentPage - (hasScreenPage ? 1 : 0);
        const startIndex = Math.max(0, participantPage) * this.pageSize;
        const endIndex = startIndex + this.pageSize;

        let visibleCount = 0;
        tileEntries.forEach(([_, tile], index) => {
            const isVisible = index >= startIndex && index < endIndex;
            tile.tileEl.style.display = isVisible ? 'flex' : 'none';
            if (isVisible) visibleCount++;
        });

        // Dynamic 1-4 card layout
        this.gridEl.className = 'video-cards-grid';
        tileEntries.forEach(([_, tile]) => {
            tile.tileEl.style.gridColumn = '';
        });
        this.gridEl.style.gridTemplateRows = '';
        if (visibleCount <= 1) {
            this.gridEl.style.gridTemplateColumns = '1fr';
            this.gridEl.style.maxWidth = '900px';
            this.gridEl.style.maxHeight = '520px';
        } else if (visibleCount === 2) {
            this.gridEl.classList.add('two-participant-layout');
            this.gridEl.style.gridTemplateColumns = 'repeat(2, 1fr)';
            this.gridEl.style.maxWidth = '1200px';
            this.gridEl.style.maxHeight = '450px';
        } else if (visibleCount === 3) {
            const visibleTiles = tileEntries
                .slice(startIndex, endIndex)
                .map(([, tile]) => tile);
            this.gridEl.classList.add('three-participant-layout');
            this.gridEl.style.gridTemplateColumns = 'repeat(4, minmax(0, 1fr))';
            this.gridEl.style.gridTemplateRows = 'repeat(2, minmax(0, 1fr))';
            this.gridEl.style.maxWidth = '1200px';
            this.gridEl.style.maxHeight = '100%';
            visibleTiles.forEach((tile, index) => {
                tile.tileEl.style.gridColumn = index === 2 ? '2 / span 2' : 'span 2';
            });
        } else {
            // Four cards use a standard 2x2 grid.
            this.gridEl.style.gridTemplateColumns = 'repeat(2, 1fr)';
            this.gridEl.style.maxWidth = '1200px';
            this.gridEl.style.maxHeight = '100%';
        }

        if (this.showingScreenPage) {
            this.paginationBar.style.display = totalPages > 1 ? 'flex' : 'none';
            this.pageText.textContent = `Shared screen · Page 1 of ${totalPages}`;
            this.btnPrev.disabled = true;
            this.btnNext.disabled = false;
        } else if (totalPages > 1) {
            this.paginationBar.style.display = 'flex';
            this.pageText.textContent = `Participants · Page ${participantPage + 1} of ${participantPageCount}`;
            this.btnPrev.disabled = this.currentPage === 0;
            this.btnNext.disabled = this.currentPage >= totalPages - 1;
        } else {
            this.paginationBar.style.display = 'none';
        }
    }

    clear() {
        this.tiles.forEach(tile => {
            if (tile.videoEl && tile.videoEl.srcObject) {
                tile.videoEl.srcObject = null;
            }
            if (tile.tileEl) tile.tileEl.remove();
        });
        this.tiles.clear();
        this.currentPage = 0;
        this.updateView();
    }
}
