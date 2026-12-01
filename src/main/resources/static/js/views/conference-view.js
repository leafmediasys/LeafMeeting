import { VideoGridComponent } from '../components/video-grid.js';
import { ControlBarComponent } from '../components/control-bar.js';
import { ChatDrawerComponent } from '../components/chat-drawer.js';
import { ParticipantsDrawerComponent } from '../components/participants-drawer.js';
import { meetingIcon } from '../utils/meeting-icons.js';
import { deviceManager } from '../services/device-manager.js';
import { stompClient } from '../services/stomp-client.js';
import { sfuMediaClient } from '../services/sfu-media-client.js';
import { apiClient } from '../services/api-client.js';
import { appState } from '../state/app-state.js';
import { eventBus } from '../state/event-bus.js';
import { BrowserMeetingRecorder } from '../services/browser-meeting-recorder.js';
import { LobbyAdmitManager } from '../services/lobby-admit-manager.js';

/**
 * Conference View Controller: The core live meeting room orchestrating
 * WebRTC media grid, control bar, side drawers, and real-time STOMP communication.
 */
export class ConferenceView {
    constructor(container, meetingId) {
        this.container = container;
        this.meetingId = meetingId;
        this.presenceTimer = null;
        this.participantReloadVersion = 0;

        this.videoGrid = null;
        this.controlBar = null;
        this.chatDrawer = null;
        this.participantsDrawer = null;
        this.stompWasConnected = false;
        this.mediaReady = false;
        this.reconnectPending = false;
        this.recoveryPromise = null;
        this.recoveryTimer = null;
        this.reconnectDisposers = [];
        this.recordingTimer = null;
        this.recordingStartedAt = null;
        this.recordingStateDisposer = null;
        this.destroyed = false;

        /** @type {LobbyAdmitManager|null} — only active for the meeting host */
        this.lobbyManager = null;
        /** Active bottom-right lobby toast cards, keyed by participantId */
        this._lobbyToasts = new Map();
        this._lobbyEventDisposers = [];
    }

    async mount() {
        this.render();
        this.recordingStateDisposer = eventBus.on('RECORDING_STATE_CHANGED', (state) => {
            if (state.isRecording) {
                this.startRecordingTimer(state.startedAt);
            } else {
                this.stopRecordingTimer();
            }
        });
        if (appState.recording.isRecording) {
            this.startRecordingTimer(appState.recording.startedAt);
        }

        const gridContainer = this.container.querySelector('#video-grid');
        const controlContainer = this.container.querySelector('#control-bar-container');
        const chatDrawerContainer = this.container.querySelector('#chat-drawer-container');
        const participantsDrawerContainer = this.container.querySelector('#participants-drawer-container');

        this.videoGrid = new VideoGridComponent(gridContainer);
        this.recorder = new BrowserMeetingRecorder(this.videoGrid);
        this.controlBar = new ControlBarComponent(controlContainer, {
            onLeave: () => this.leaveMeeting(),
            recorder: this.recorder,
            meetingId: this.meetingId
        });
        this.chatDrawer = new ChatDrawerComponent(chatDrawerContainer);
        this.participantsDrawer = new ParticipantsDrawerComponent(participantsDrawerContainer);

        await this.initializeMeetingState();
        await this.connectRealtimeAndMedia();

        this.beforeUnloadHandler = () => {
            if (this.meetingId) {
                const token = appState.token;
                const headers = token ? { 'Authorization': `Bearer ${token}` } : {};
                fetch(`/api/v1/meetings/${this.meetingId}/leave`, {
                    method: 'POST',
                    headers,
                    keepalive: true
                }).catch(() => {});
            }
        };
        window.addEventListener('beforeunload', this.beforeUnloadHandler);
    }

    render() {
        this.container.innerHTML = `
            <div class="conference-layout">
                <!-- Conference Header -->
                <header class="conference-header">
                    <div class="meeting-info">
                        <span class="logo-icon" style="font-size: 1.25rem;">${meetingIcon('camera')}</span>
                        <div>
                            <span id="header-meeting-title" style="font-weight: 600;">Meeting</span>
                            <span id="header-meeting-code" style="font-size: 0.8rem; color: var(--text-muted); margin-left: 0.5rem;"></span>
                        </div>
                    </div>
                    <div style="display: flex; align-items: center; gap: 1rem;">
                        <div id="recording-live-indicator" class="rec-indicator" style="display: none;">
                            <span class="rec-dot"></span>
                            <span>REC</span>
                            <span id="recording-live-time">00:00</span>
                        </div>
                        <button id="btn-copy-invite" class="btn btn-secondary btn-sm">${meetingIcon('clipboard')} Copy Invite</button>
                    </div>
                </header>

                <!-- Video Grid & Drawers Workspace -->
                <div class="conference-body">
                    <div class="video-grid-container">
                        <div id="video-grid" class="video-grid"></div>
                    </div>
                    <div id="chat-drawer-container"></div>
                    <div id="participants-drawer-container"></div>
                </div>

                <!-- Bottom Floating Controls -->
                <div id="control-bar-container"></div>

                <!-- Meeting-Ended Overlay -->
                <div id="meeting-ended-overlay" style="display:none; position:fixed; inset:0; background:rgba(0,0,0,0.85); z-index:9999; align-items:center; justify-content:center; flex-direction:column; gap:1rem;">
                    <div style="text-align:center; padding:2rem; background:var(--bg-secondary); border-radius:var(--radius-lg); border:1px solid var(--border-color); max-width:400px; width:90%;">
                        <div id="overlay-icon" style="font-size:3rem; margin-bottom:1rem;">${meetingIcon('hand')}</div>
                        <h2 id="overlay-title" style="margin-bottom:0.5rem;">Meeting Ended</h2>
                        <p id="overlay-message" style="color:var(--text-muted); margin-bottom:1.5rem; font-size:0.9rem;"></p>
                        <button id="overlay-btn-home" class="btn btn-primary" style="width:100%;">Go to Home</button>
                    </div>
                </div>
            </div>
        `;
    }

    showEndedOverlay(icon, title, message) {
        const overlay = this.container.querySelector('#meeting-ended-overlay');
        if (!overlay) return;

        overlay.querySelector('#overlay-icon').innerHTML = icon;
        overlay.querySelector('#overlay-title').textContent = title;
        overlay.querySelector('#overlay-message').textContent = message;
        overlay.style.display = 'flex';
        overlay.querySelector('#overlay-btn-home').onclick = () => {
            window.location.hash = '#/home';
        };
        window.setTimeout(() => {
            window.location.hash = '#/home';
        }, 5000);
    }

    async initializeMeetingState() {
        try {
            // Ensure current user is hydrated
            if (!appState.currentUser && appState.token) {
                try {
                    await apiClient.loadCurrentUser();
                } catch {
                }
            }

            const meeting = await apiClient.getMeeting(this.meetingId);
            this.meetingId = meeting.id;
            this.controlBar.setMeetingId(this.meetingId);
            appState.activeMeeting = meeting;
            try {
                const configuration = await apiClient.getMeetingConfiguration(this.meetingId);
                this.controlBar.setMeetingConfiguration(configuration);
            } catch {
                eventBus.emit('TOAST_MESSAGE', {
                    type: 'warning',
                    text: 'Meeting options could not be loaded; default controls remain available.'
                });
            }

            try {
                const startResp = await apiClient.startMeeting(this.meetingId);
                if (startResp?.sfuSession?.sfuRoomId) {
                    appState.setMeeting(meeting, startResp.meetingSessionId, startResp.sfuSession);
                } else {
                    appState.setMeeting(meeting, startResp?.meetingSessionId ?? null, null);
                }
            } catch {
                appState.setMeeting(meeting, null, null);
            }

            const titleEl = this.container.querySelector('#header-meeting-title');
            const codeEl = this.container.querySelector('#header-meeting-code');
            if (titleEl) titleEl.textContent = meeting.meetingName || 'Live Conference';
            if (codeEl) codeEl.textContent = `(${meeting.meetingCode || meeting.id})`;

            const copyBtn = this.container.querySelector('#btn-copy-invite');
            if (copyBtn) {
                copyBtn.onclick = () => {
                    const inviteUrl = `${window.location.origin}/#/meet/${meeting.id}/lobby`;
                    navigator.clipboard.writeText(inviteUrl);
                    eventBus.emit('TOAST_MESSAGE', { type: 'success', text: 'Invite link copied to clipboard!' });
                };
            }

            // Initialize the lobby manager if the current user is the host
            this._initLobbyManagerIfHost();

            // Load initial participants list
            await this.reloadParticipants();
        } catch {
        }
    }

    /**
     * Initializes the LobbyAdmitManager for the meeting host, wires up the
     * participants drawer, and sets up bottom-right toast notifications for
     * waiting participants. No-op for non-hosts.
     */
    _initLobbyManagerIfHost() {
        if (this.lobbyManager) return;
        const currentUserId = String(appState.currentUser?.id || '').toLowerCase();
        const hostUserId = String(appState.activeMeeting?.hostUserId || '').toLowerCase();
        if (!currentUserId || currentUserId !== hostUserId) {
            return;
        }

        // Create the manager
        this.lobbyManager = new LobbyAdmitManager(this.meetingId);

        // Wire up the participants drawer
        if (this.participantsDrawer) {
            this.participantsDrawer.setLobbyManager(this.lobbyManager);
        }

        // Only a live join request should create a notification. Queue hydration
        // after joining/reloading should not replay old request notifications.
        this._lobbyEventDisposers.push(
            eventBus.on('LOBBY_REQUEST_RECEIVED', ({ entry }) => {
                this._showLobbyToast(entry);
            })
        );

        // When an entry is updated (admitting/denying/error) → update the toast
        this._lobbyEventDisposers.push(
            eventBus.on('LOBBY_ENTRY_UPDATED', ({ entry }) => {
                this._updateLobbyToast(entry);
            })
        );

        // When an entry is removed → dismiss the toast
        this._lobbyEventDisposers.push(
            eventBus.on('LOBBY_ENTRY_REMOVED', ({ participantId }) => {
                this._dismissLobbyToast(participantId);
            })
        );

        // When the previous stale card is cancelled → remove its toast
        this._lobbyEventDisposers.push(
            eventBus.on('LOBBY_ENTRY_CANCELLED', ({ participantId }) => {
                this._dismissLobbyToast(participantId);
            })
        );
        // Note: lobbyManager.start() is called in connectRealtimeAndMedia after STOMP connects.
    }

    // -------------------------------------------------------------------------
    // Bottom-right lobby toast notifications (host only)
    // -------------------------------------------------------------------------

    /**
     * Shows a persistent action card in the bottom-right toast area.
     * Does NOT auto-dismiss — it stays until the host acts or an error occurs.
     */
    _showLobbyToast(entry) {
        const toastContainer = document.getElementById('toast-container');
        if (!toastContainer) return;

        // Remove any stale card for the same participantId first
        this._dismissLobbyToast(entry.participantId);

        const card = document.createElement('div');
        card.className = 'toast toast-info lobby-admit-toast';
        card.dataset.participantId = entry.participantId;
        card.style.cssText = `
            padding: 0.65rem 0.75rem;
            min-width: 260px;
            max-width: 320px;
        `;

        const initial = (entry.displayName || '?').substring(0, 1).toUpperCase();

        card.innerHTML = `
            <div style="display:flex; align-items:flex-start; gap:0.5rem;">
                <div class="avatar participant-initial"
                     style="width:30px; height:30px; font-size:0.8rem; flex-shrink:0; margin-top:1px;">${initial}</div>
                <div style="flex:1; min-width:0;">
                    <div style="font-weight:600; font-size:0.85rem; white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">
                        ${this._escapeHtml(entry.displayName)}
                    </div>
                    <div class="lobby-toast-status" style="font-size:0.78rem; color:var(--warning-color, #f59e0b); margin-top:1px;">
                        Waiting to join
                    </div>
                    <div class="lobby-toast-actions" style="display:flex; gap:0.4rem; margin-top:0.5rem;">
                        <button class="btn btn-primary btn-sm lobby-toast-admit"
                                style="font-size:0.78rem; padding:0.25rem 0.65rem;">Admit</button>
                        <button class="btn btn-danger btn-sm lobby-toast-deny"
                                style="font-size:0.78rem; padding:0.25rem 0.65rem;">Deny</button>
                    </div>
                </div>
            </div>
        `;

        // Admit button
        card.querySelector('.lobby-toast-admit').onclick = (e) => {
            e.stopPropagation();
            if (this.lobbyManager) this.lobbyManager.admit(entry.participantId);
        };

        // Deny button
        card.querySelector('.lobby-toast-deny').onclick = (e) => {
            e.stopPropagation();
            if (this.lobbyManager) this.lobbyManager.deny(entry.participantId);
        };

        toastContainer.appendChild(card);
        this._lobbyToasts.set(entry.participantId, card);
    }

    /**
     * Updates the toast card to reflect the current status of an entry.
     */
    _updateLobbyToast(entry) {
        const card = this._lobbyToasts.get(entry.participantId);
        if (!card) return;

        const statusEl = card.querySelector('.lobby-toast-status');
        const actionsEl = card.querySelector('.lobby-toast-actions');

        if (entry.status === 'admitting') {
            if (statusEl) { statusEl.textContent = 'Admitting…'; statusEl.style.color = 'var(--success-color, #22c55e)'; }
            if (actionsEl) actionsEl.style.display = 'none';
        } else if (entry.status === 'denying') {
            if (statusEl) { statusEl.textContent = 'Denying…'; statusEl.style.color = 'var(--text-muted)'; }
            if (actionsEl) actionsEl.style.display = 'none';
        } else if (entry.status === 'error') {
            if (statusEl) {
                statusEl.textContent = entry.errorText || 'Action failed';
                statusEl.style.color = 'var(--danger-color, #ef4444)';
            }
            if (actionsEl) actionsEl.style.display = 'none';
            // Auto-dismiss in 3.5 s (matches manager timeout)
            setTimeout(() => this._dismissLobbyToast(entry.participantId), 3500);
        }
    }

    /** Removes the bottom-right lobby toast for a given participantId */
    _dismissLobbyToast(participantId) {
        const card = this._lobbyToasts.get(participantId);
        if (!card) return;
        card.style.animation = 'fadeOut 0.3s forwards';
        setTimeout(() => { card.remove(); }, 300);
        this._lobbyToasts.delete(participantId);
    }

    _escapeHtml(text) {
        const d = document.createElement('div');
        d.textContent = text || '';
        return d.innerHTML;
    }

    /**
     * Fetches participants from the API and updates appState.participants.
     * Keyed by userId (string) so video-grid can look up by SFU peerId.
     */
    async reloadParticipants() {
        const reloadVersion = ++this.participantReloadVersion;
        try {
            const result = await apiClient.listParticipants(this.meetingId, 0, 100);
            if (reloadVersion !== this.participantReloadVersion) return;
            const list = result.content || result;
            appState.participants.clear();
            list.forEach(p => {
                if (p.leftAt != null) {
                    if (p.userId) {
                        const peerId = String(p.userId);
                        this.videoGrid?.removeTile(`remote-${peerId}`);
                        this.videoGrid?.removeTile(`screen-${peerId}`);
                        sfuMediaClient.removeRemotePeer(peerId);
                    }
                    return;
                }
                // Key by userId (SFU peerId = userId string)
                if (p.userId) {
                    const uId = String(p.userId);
                    sfuMediaClient.allowRemotePeer(uId);
                    appState.participants.set(uId, p);
                    appState.participants.set(uId.toLowerCase(), p);
                }
                // Also key by participant session id as fallback
                if (p.id) {
                    const pId = String(p.id);
                    appState.participants.set(pId, p);
                    appState.participants.set(pId.toLowerCase(), p);
                }

                if (p.userId && p.admissionStatus === 'ADMITTED'
                        && appState.currentUser
                        && String(p.userId).toLowerCase() !== String(appState.currentUser.id).toLowerCase()) {
                    eventBus.emit('PARTICIPANT_ACTIVE', { peerId: String(p.userId), participant: p });
                }
            });
            if (this.lobbyManager) {
                this.lobbyManager.syncWaitingParticipants(list);
            }
            eventBus.emit('PARTICIPANTS_UPDATED');
        } catch {
        }
    }

    async connectRealtimeAndMedia() {
        const meetingId = this.meetingId;
        if (!appState.currentUser || !appState.currentUser.id) {
            throw new Error('Authenticated user identity is unavailable');
        }
        try {
            await apiClient.joinMeeting(meetingId);
        } catch {
        }
        const currentUserId = String(appState.currentUser.id);
        this.reconnectDisposers.push(eventBus.on('STOMP_CONNECTED', () => {
            if (!this.stompWasConnected) {
                this.stompWasConnected = true;
                if (this.mediaReady) {
                    this.publishLocalMediaState();
                    stompClient.send(`/app/meetings/${this.meetingId}/participants/state`, {
                        eventType: 'PARTICIPANT_MEDIA_STATE_REQUEST',
                        payload: {}
                    });
                }
                return;
            }
            if (this.mediaReady) {
                this.recoverMeetingSession();
            } else {
                this.reconnectPending = true;
            }
        }));
        this.reconnectDisposers.push(eventBus.on('STOMP_DISCONNECTED', () => {
            if (!this.destroyed) {
                eventBus.emit('TOAST_MESSAGE', {
                    type: 'warning',
                    text: 'Connection interrupted. Reconnecting to the meeting...'
                });
            }
        }));
        this.reconnectDisposers.push(eventBus.on('SFU_RECONNECT_REQUESTED', () => {
            if (this.mediaReady) {
                this.recoverMeetingSession();
            } else {
                this.reconnectPending = true;
            }
        }));

        // 1. Connect STOMP WebSocket
        try {
            await stompClient.connect();
        } catch {
        }
        this.initializeRealtimeSubscriptions(meetingId);

        // Start the lobby manager after STOMP is connected so it can subscribe
        if (this.lobbyManager) {
            this.lobbyManager.start();
        }

        await this.reloadParticipants();
        this.startPresenceHeartbeat();

        // 2. Connect WebRTC Media Stream to SFU
        try {
            let localStream = deviceManager.localStream;
            if (!localStream) {
                localStream = await deviceManager.startLocalStream();
            }

            // Use a VIDEO-ONLY stream for local preview to prevent self-audio
            const localVideoOnlyStream = new MediaStream(localStream.getVideoTracks());
            this.videoGrid.addOrUpdateTile(
                'local',
                localVideoOnlyStream,
                (appState.currentUser && appState.currentUser.name) || 'You',
                true
            );

            let sfuSession = appState.sfuSession;
            if (!sfuSession || !sfuSession.sfuRoomId) {
                try {
                    const startResp = await apiClient.startMeeting(this.meetingId);
                    if (startResp && startResp.sfuSession) {
                        appState.setMeeting(appState.activeMeeting, startResp.meetingSessionId, startResp.sfuSession);
                        sfuSession = startResp.sfuSession;
                    }
                } catch {}
            }

            if (sfuSession && sfuSession.sfuRoomId) {
                await sfuMediaClient.connect(
                    sfuSession.sfuEndpoint,
                    sfuSession.sfuRoomId,
                    currentUserId.toString(),
                    localStream   // full stream (audio+video) goes to SFU/WebRTC
                );
            }
        } catch {}
        this.mediaReady = true;
        this.publishLocalMediaState();
        stompClient.send(`/app/meetings/${meetingId}/participants/state`, {
            eventType: 'PARTICIPANT_MEDIA_STATE_REQUEST',
            payload: {}
        });
        if (this.reconnectPending) {
            this.reconnectPending = false;
            this.recoverMeetingSession();
        }
    }

    initializeRealtimeSubscriptions(meetingId) {
        if (this.subscriptionsInitialized) return;
        this.subscriptionsInitialized = true;
        stompClient.subscribe(`/topic/meetings/${meetingId}/lifecycle`, (event) => {
            if (event.eventType === 'MEETING_ENDED') {
                this.stopPresenceHeartbeat();
                sfuMediaClient.disconnect();
                stompClient.disconnect();
                deviceManager.stopLocalStream();
                this.showEndedOverlay(meetingIcon('close'), 'Meeting Ended', 'The host has ended this meeting. You will be redirected to Home.');
            }
        });

        stompClient.subscribe(`/topic/meetings/${meetingId}/messages`, (event) => {
            if (event.payload && event.payload.message) {
                appState.addChatMessage(event.payload.message);
            }
        });

        stompClient.subscribe(`/topic/meetings/${meetingId}/recordings`, (event) => {
            const recIndicator = this.container.querySelector('#recording-live-indicator');
            if (event.eventType === 'RECORDING_STARTED') {
                appState.setRecordingState(true);
                if (recIndicator) recIndicator.style.display = 'flex';
                eventBus.emit('TOAST_MESSAGE', { type: 'info', text: 'Meeting is now being recorded.' });
            } else if (event.eventType === 'RECORDING_STOPPED' || event.eventType === 'RECORDING_READY') {
                appState.setRecordingState(false);
                if (recIndicator) recIndicator.style.display = 'none';
                eventBus.emit('TOAST_MESSAGE', { type: 'info', text: 'Recording ended.' });
            }
        });

        stompClient.subscribe(`/topic/meetings/${meetingId}/participants`, async (event) => {
            if (event.eventType === 'PARTICIPANT_MEDIA_STATE_REQUEST') {
                this.publishLocalMediaState();
                return;
            }
            if (event.eventType === 'PARTICIPANT_STATE_CHANGED') {
                if (event.actorUserId && event.payload) {
                    this.videoGrid.updateParticipantMediaState(event.actorUserId, event.payload);
                }
                return;
            }
            if (event.payload?.participant) {
                appState.updateParticipant(event.payload.participant);
            }
            const leftUserId = event.eventType === 'PARTICIPANT_LEFT'
                ? event.actorUserId || event.payload?.participant?.userId
                : null;
            if (event.eventType === 'PARTICIPANT_LEFT') {
                if (leftUserId) {
                    appState.removeParticipant(leftUserId);
                }
            }
            await this.reloadParticipants();

            if (leftUserId) {
                const participantIsActive = appState.participants.has(String(leftUserId))
                    || appState.participants.has(String(leftUserId).toLowerCase());
                if (participantIsActive) {
                    sfuMediaClient.allowRemotePeer(leftUserId);
                } else {
                    this.videoGrid.removeTile('remote-' + leftUserId);
                    this.videoGrid.removeTile('screen-' + leftUserId);
                    sfuMediaClient.removeRemotePeer(leftUserId);
                }
            }

            sfuMediaClient.subscribeToRemoteProducers().catch(() => {});
        });

        this.reconnectDisposers.push(eventBus.on('PARTICIPANTS_RELOAD_REQUESTED', async () => {
            await this.reloadParticipants();
        }));

        stompClient.subscribe(`/user/queue/meetings/${meetingId}/moderation`, async (event) => {
            if (event.eventType === 'MUTE_PARTICIPANT') {
                const micMuted = await deviceManager.setMicMuted(true);
                if (micMuted === null) {
                    eventBus.emit('TOAST_MESSAGE', {
                        type: 'error',
                        text: 'The host requested a mute, but no microphone track is available.'
                    });
                } else {
                    eventBus.emit('TOAST_MESSAGE', { type: 'warning', text: 'You have been muted by the host.' });
                }
            } else if (event.eventType === 'KICK_PARTICIPANT') {
                eventBus.emit('TOAST_MESSAGE', { type: 'error', text: 'You have been removed from the meeting.' });
                this.leaveMeeting();
            }
        });

        this._initLobbyManagerIfHost();
        if (this.lobbyManager) {
            this.lobbyManager.start();
        }
    }

    recoverMeetingSession() {
        if (this.destroyed || this.recoveryPromise) return this.recoveryPromise;
        this.recoveryPromise = (async () => {
            try {
                await apiClient.joinMeeting(this.meetingId);
                await this.reloadParticipants();
                let localStream = deviceManager.localStream;
                if (!localStream) {
                    localStream = await deviceManager.startLocalStream();
                }
                await sfuMediaClient.reconnect(localStream);
                this.publishLocalMediaState();
            } catch (error) {
                eventBus.emit('TOAST_MESSAGE', {
                    type: 'warning',
                    text: 'Reconnection is taking longer than expected. Retrying...'
                });
                if (!this.destroyed && !this.recoveryTimer) {
                    this.recoveryTimer = setTimeout(() => {
                        this.recoveryTimer = null;
                        this.recoverMeetingSession();
                    }, 5000);
                }
            } finally {
                this.recoveryPromise = null;
            }
        })();
        return this.recoveryPromise;
    }

    publishLocalMediaState() {
        if (!appState.activeMeeting) return;
        stompClient.send(`/app/meetings/${appState.activeMeeting.id}/participants/state`, {
            eventType: 'PARTICIPANT_STATE_CHANGED',
            payload: {
                cameraOff: appState.localMedia.camOff,
                microphoneMuted: appState.localMedia.micMuted
            }
        });
    }

    stopReconnectHandling() {
        this.destroyed = true;
        if (this.recoveryTimer) {
            clearTimeout(this.recoveryTimer);
            this.recoveryTimer = null;
        }
        this.reconnectDisposers.forEach(dispose => dispose());
        this.reconnectDisposers = [];
        // Clean up lobby manager and event listeners
        this._lobbyEventDisposers.forEach(dispose => dispose());
        this._lobbyEventDisposers = [];
        if (this.lobbyManager) {
            this.lobbyManager.destroy();
            this.lobbyManager = null;
        }
        // Dismiss any open lobby toasts
        this._lobbyToasts.forEach((card) => card.remove());
        this._lobbyToasts.clear();
    }

    startPresenceHeartbeat() {
        this.stopPresenceHeartbeat();
        this.presenceTimer = setInterval(() => {
            if (stompClient.connected && appState.activeMeeting) {
                stompClient.send(`/app/meetings/${this.meetingId}/presence`, {
                    eventType: 'HEARTBEAT',
                    payload: {}
                });
            }
        }, 15000);
    }

    stopPresenceHeartbeat() {
        if (this.presenceTimer) {
            clearInterval(this.presenceTimer);
            this.presenceTimer = null;
        }
    }

    startRecordingTimer(startedAt) {
        this.stopRecordingTimer();
        const indicator = this.container.querySelector('#recording-live-indicator');
        const timer = this.container.querySelector('#recording-live-time');
        if (!indicator || !timer) return;

        indicator.style.display = 'flex';
        const startTime = startedAt ? new Date(startedAt).getTime() : Date.now();
        this.recordingStartedAt = Number.isFinite(startTime) ? startTime : Date.now();

        const updateTimer = () => {
            const elapsedSeconds = Math.max(0, Math.floor((Date.now() - this.recordingStartedAt) / 1000));
            const hours = Math.floor(elapsedSeconds / 3600);
            const minutes = Math.floor((elapsedSeconds % 3600) / 60);
            const seconds = elapsedSeconds % 60;
            timer.textContent = hours > 0
                ? `${String(hours).padStart(2, '0')}:${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`
                : `${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`;
        };

        updateTimer();
        this.recordingTimer = setInterval(updateTimer, 1000);
    }

    stopRecordingTimer() {
        if (this.recordingTimer) {
            clearInterval(this.recordingTimer);
            this.recordingTimer = null;
        }
        const indicator = this.container.querySelector('#recording-live-indicator');
        if (indicator) indicator.style.display = 'none';
    }

    async leaveMeeting() {
        if (appState.recording.isRecording) {
            try {
                const file = await this.recorder.stop();
                const recording = await apiClient.stopRecording(
                    this.meetingId, appState.recording.recordingId, file);
                appState.setRecordingState(false);
                eventBus.emit('TOAST_MESSAGE', {
                    type: recording.recordingStatus === 'READY' ? 'success' : 'error',
                    text: recording.recordingStatus === 'READY'
                        ? 'Recording stopped and saved to storage.'
                        : 'Recording stopped, but no recording file could be saved.'
                });
            } catch (error) {
                eventBus.emit('TOAST_MESSAGE', {
                    type: 'error',
                    text: error.message || 'Could not save the recording before leaving.'
                });
                return;
            }
        }
        this.stopReconnectHandling();
        this.stopPresenceHeartbeat();

        try {
            await apiClient.leaveMeeting(this.meetingId);
        } catch {
        }

        sfuMediaClient.disconnect();
        stompClient.disconnect();
        deviceManager.stopLocalStream();

        window.location.hash = '#/home';
    }

    destroy() {
        this.stopReconnectHandling();
        this.stopRecordingTimer();
        if (this.recordingStateDisposer) {
            this.recordingStateDisposer();
            this.recordingStateDisposer = null;
        }
        if (this.controlBar) this.controlBar.destroy();
        if (this.beforeUnloadHandler) {
            window.removeEventListener('beforeunload', this.beforeUnloadHandler);
            this.beforeUnloadHandler = null;
        }
        this.stopPresenceHeartbeat();
        sfuMediaClient.disconnect();
        stompClient.disconnect();
        deviceManager.stopLocalStream();
        if (this.videoGrid) this.videoGrid.clear();
        this.container.innerHTML = '';
    }
}
