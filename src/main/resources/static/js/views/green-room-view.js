import { deviceManager } from '../services/device-manager.js';
import { apiClient } from '../services/api-client.js';
import { stompClient } from '../services/stomp-client.js';
import { appState } from '../state/app-state.js';
import { eventBus } from '../state/event-bus.js';
import { meetingIcon } from '../utils/meeting-icons.js';

/**
 * Green Room (Pre-Join Lobby) View Controller for testing camera/mic hardware,
 * selecting devices, and handling the Host Waiting Room admission queue.
 */
export class GreenRoomView {
    constructor(container, meetingId) {
        this.container = container;
        this.meetingId = meetingId;
        this.devices = { audioInputs: [], videoInputs: [] };
        this.isWaiting = false;
        this.localStream = null;
        this.admissionSubscription = null;
    }

    async mount() {
        if (appState.token && !appState.currentUser) {
            try {
                await apiClient.loadCurrentUser();
            } catch {
                appState.clearAuth();
                window.location.hash = '#/login';
                return;
            }
        }

        this.render();
        await this.initMeeting();
        await this.initHardware();
        this.bindEvents();
    }

    async initMeeting() {
        try {
            const meeting = await apiClient.getMeeting(this.meetingId);
            this.meetingId = meeting.id; // Canonical UUID
            appState.activeMeeting = meeting;
            const titleEl = this.container.querySelector('#lobby-meeting-title');
            if (titleEl) {
                titleEl.textContent = `Ready to join: ${meeting.meetingName}?`;
            }
        } catch (err) {
            eventBus.emit('TOAST_MESSAGE', {
                type: 'error',
                text: err.message || `Meeting was not found.`
            });
        }
    }

    render() {
        this.container.innerHTML = `
            <div class="centered-page lobby-page">
                <div class="card lobby-card">
                    <div class="lobby-heading">
                        <h2 id="lobby-meeting-title">Ready to join?</h2>
                        <p>Check your audio and video before entering the meeting room.</p>
                    </div>

                    <!-- Video Preview & Audio Level Area -->
                    <div class="lobby-preview">
                        <video id="lobby-preview-video" autoplay playsinline muted></video>
                        <div id="lobby-cam-placeholder" class="video-placeholder" aria-hidden="true">
                            <div class="avatar-lg">${meetingIcon('user')}</div>
                        </div>
                        <!-- Controls on Preview -->
                        <div class="lobby-preview-controls">
                            <button id="lobby-btn-mic" class="btn-ctrl" title="Mute Microphone" aria-label="Mute Microphone">${meetingIcon('microphone')}</button>
                            <button id="lobby-btn-cam" class="btn-ctrl" title="Turn Camera Off" aria-label="Turn Camera Off">${meetingIcon('camera')}</button>
                        </div>
                    </div>

                    <!-- Audio Volume Bar (VU Meter) -->
                    <div class="lobby-audio-level">
                        <div class="lobby-audio-labels">
                            <span>Microphone Level</span>
                            <span id="vu-level-text">0%</span>
                        </div>
                        <div class="vu-meter-bar">
                            <div id="lobby-vu-fill" class="vu-meter-fill"></div>
                        </div>
                    </div>

                    <!-- Device Selectors -->
                    <div class="device-grid lobby-device-grid">
                        <div class="form-group">
                            <label class="form-label">Camera</label>
                            <select id="select-camera" class="form-control"></select>
                        </div>
                        <div class="form-group">
                            <label class="form-label">Microphone</label>
                            <select id="select-mic" class="form-control"></select>
                        </div>
                    </div>

                    <div class="form-group lobby-name-field">
                        <label class="form-label" for="display-name-input">Your name</label>
                        <input type="text" id="display-name-input" class="form-control" required maxlength="150" placeholder="Jane Doe">
                    </div>

                    <div id="waiting-room-alert" class="lobby-waiting-alert" role="status" aria-live="polite">
                        <p id="waiting-room-message">You will join the meeting once the host admits you.</p>
                    </div>

                    <div class="lobby-actions">
                        <a href="#/home" class="btn btn-secondary">Back to Home</a>
                        <button id="btn-join-meeting" class="btn btn-primary btn-lg">Join Meeting</button>
                    </div>
                </div>
            </div>
        `;

        const nameInput = this.container.querySelector('#display-name-input');
        if (nameInput && appState.currentUser) {
            nameInput.value = appState.currentUser.name || '';
            nameInput.readOnly = true;
        }
    }

    async initHardware() {
        try {
            this.localStream = await deviceManager.startLocalStream();
            const previewVideo = this.container.querySelector('#lobby-preview-video');
            if (previewVideo) {
                previewVideo.srcObject = this.localStream;
            }

            // Hook up live VU meter
            const vuFill = this.container.querySelector('#lobby-vu-fill');
            const vuText = this.container.querySelector('#vu-level-text');
            deviceManager.onAudioLevel((level) => {
                if (vuFill) vuFill.style.width = `${level}%`;
                if (vuText) vuText.textContent = `${level}%`;
            });

            // Populate device dropdowns
            this.devices = await deviceManager.enumerateDevices();
            const selectCam = this.container.querySelector('#select-camera');
            const selectMic = this.container.querySelector('#select-mic');

            if (selectCam) {
                selectCam.innerHTML = this.devices.videoInputs.map(d =>
                    `<option value="${d.deviceId}">${d.label || 'Camera ' + d.deviceId.substring(0, 5)}</option>`
                ).join('') || '<option value="">Default Camera</option>';
            }

            if (selectMic) {
                selectMic.innerHTML = this.devices.audioInputs.map(d =>
                    `<option value="${d.deviceId}">${d.label || 'Microphone ' + d.deviceId.substring(0, 5)}</option>`
                ).join('') || '<option value="">Default Microphone</option>';
            }
        } catch {}
        this.syncMediaControls();
    }

    syncMediaControls() {
        const micButton = this.container.querySelector('#lobby-btn-mic');
        const camButton = this.container.querySelector('#lobby-btn-cam');
        const previewVideo = this.container.querySelector('#lobby-preview-video');
        const cameraPlaceholder = this.container.querySelector('#lobby-cam-placeholder');
        const audioTracks = deviceManager.localStream?.getAudioTracks() || [];
        const videoTracks = deviceManager.localStream?.getVideoTracks() || [];
        const micMuted = appState.localMedia.micMuted;
        const camOff = appState.localMedia.camOff;

        if (micButton) {
            micButton.disabled = audioTracks.length === 0;
            micButton.classList.toggle('active-danger', micMuted);
            micButton.innerHTML = meetingIcon(micMuted ? 'microphoneOff' : 'microphone');
            micButton.title = micMuted ? 'Unmute Microphone' : 'Mute Microphone';
            micButton.setAttribute('aria-label', micButton.title);
            micButton.setAttribute('aria-pressed', String(micMuted));
        }
        if (camButton) {
            camButton.disabled = videoTracks.length === 0;
            camButton.classList.toggle('active-danger', camOff);
            camButton.innerHTML = meetingIcon(camOff ? 'cameraOff' : 'camera');
            camButton.title = camOff ? 'Turn Camera On' : 'Turn Camera Off';
            camButton.setAttribute('aria-label', camButton.title);
            camButton.setAttribute('aria-pressed', String(camOff));
        }
        if (previewVideo) previewVideo.style.display = camOff ? 'none' : 'block';
        if (cameraPlaceholder) cameraPlaceholder.style.display = camOff ? 'flex' : 'none';
    }

    bindEvents() {
        const btnMic = this.container.querySelector('#lobby-btn-mic');
        const btnCam = this.container.querySelector('#lobby-btn-cam');
        const btnJoin = this.container.querySelector('#btn-join-meeting');
        const selectCam = this.container.querySelector('#select-camera');
        const selectMic = this.container.querySelector('#select-mic');
        this.syncMediaControls();

        if (btnMic) {
            btnMic.onclick = () => {
                deviceManager.toggleMic();
                this.syncMediaControls();
            };
        }

        if (btnCam) {
            btnCam.onclick = () => {
                deviceManager.toggleCam();
                this.syncMediaControls();
            };
        }

        if (selectCam) {
            selectCam.onchange = () => {
                deviceManager.startLocalStream(selectMic ? selectMic.value : null, selectCam.value).then(s => {
                    const videoEl = this.container.querySelector('#lobby-preview-video');
                    videoEl.srcObject = s;
                    this.syncMediaControls();
                });
            };
        }

        if (selectMic) {
            selectMic.onchange = () => {
                deviceManager.startLocalStream(selectMic.value, selectCam ? selectCam.value : null).then(stream => {
                    const videoEl = this.container.querySelector('#lobby-preview-video');
                    if (videoEl) {
                        videoEl.srcObject = stream;
                    }
                    this.syncMediaControls();
                });
            };
        }

        if (btnJoin) {
            btnJoin.onclick = async () => {
                btnJoin.disabled = true;
                btnJoin.textContent = 'Joining...';

                try {
                    await stompClient.connect();
                    this.admissionSubscription = stompClient.subscribe(
                        `/user/queue/meetings/${this.meetingId}/admission`,
                        event => this.handleAdmissionEvent(event)
                    );
                    const participantResp = await apiClient.joinMeeting(this.meetingId);

                    if (participantResp.admissionStatus === 'WAITING') {
                        this.isWaiting = true;
                        this.container.querySelector('.lobby-card').classList.add('is-awaiting-admission');
                        this.container.querySelector('#waiting-room-message').textContent =
                            'Your request was sent. You will join when the host admits you.';
                        btnJoin.disabled = true;
                        btnJoin.textContent = 'Waiting for host';
                    } else {
                        this.admissionSubscription?.();
                        this.admissionSubscription = null;
                        // Admitted immediately
                        window.location.hash = `#/meet/${this.meetingId}`;
                    }
                } catch (err) {
                    btnJoin.disabled = false;
                    btnJoin.textContent = 'Join Meeting';
                    eventBus.emit('TOAST_MESSAGE', { type: 'error', text: err.message || 'Failed to join meeting.' });
                }
            };
        }
    }

    handleAdmissionEvent(event) {
        const participant = event.payload?.participant;
        const admittedUserId = participant?.userId;
        if (event.meetingId !== this.meetingId) {
            return;
        }
        if (event.eventType === 'PARTICIPANT_DENIED'
                && admittedUserId
                && String(admittedUserId).toLowerCase() === String(appState.currentUser?.id).toLowerCase()) {
            this.isWaiting = false;
            const message = this.container.querySelector('#waiting-room-alert p');
            const joinButton = this.container.querySelector('#btn-join-meeting');
            if (message) message.textContent = 'The host denied your request to join.';
            if (joinButton) {
                joinButton.disabled = false;
                joinButton.textContent = 'Request again';
            }
            this.container.querySelector('.lobby-card')?.classList.remove('is-awaiting-admission');
            return;
        }
        if ((event.eventType === 'PARTICIPANT_ADMITTED' || event.eventType === 'ADMISSION_APPROVED')
                && admittedUserId
                && String(admittedUserId).toLowerCase() === String(appState.currentUser?.id).toLowerCase()) {
            this.isWaiting = false;
            const message = this.container.querySelector('#waiting-room-alert p');
            const joinButton = this.container.querySelector('#btn-join-meeting');
            if (message) message.textContent = 'You have been admitted. Joining the meeting...';
            if (joinButton) joinButton.textContent = 'Joining...';
            window.location.hash = `#/meet/${this.meetingId}`;
            return;
        }
    }

    destroy() {
        this.isWaiting = false;
        this.admissionSubscription?.();
        this.admissionSubscription = null;
        // Leave local stream running if navigating to active conference, otherwise stop
        if (!window.location.hash.startsWith('#/meet/')) {
            deviceManager.stopLocalStream();
        }
        this.container.innerHTML = '';
    }
}
