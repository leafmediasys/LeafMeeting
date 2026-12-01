import { deviceManager } from '../services/device-manager.js';
import { apiClient } from '../services/api-client.js';
import { stompClient } from '../services/stomp-client.js';
import { appState } from '../state/app-state.js';
import { eventBus } from '../state/event-bus.js';
import { sfuMediaClient } from '../services/sfu-media-client.js';
import { meetingIcon } from '../utils/meeting-icons.js';

/**
 * Control Bar Component providing interactive hardware controls,
 * screensharing, recording triggers, and drawer toggles.
 */
export class ControlBarComponent {
    constructor(container, options = {}) {
        this.container = container;
        this.options = options;
        this.mediaDisposers = [];
        this.render();
        this.bindEvents();
    }

    render() {
        this.container.className = 'control-bar';
        this.container.innerHTML = `
            <div class="control-group">
                <button id="btn-mic" class="btn-ctrl" title="Mute Microphone" aria-label="Mute Microphone">${meetingIcon('microphone')}</button>
                <button id="btn-cam" class="btn-ctrl" title="Turn Camera Off" aria-label="Turn Camera Off">${meetingIcon('camera')}</button>
                <button id="btn-screen" class="btn-ctrl" title="Share Screen" aria-label="Share Screen" aria-pressed="false">${meetingIcon('screenShare')}</button>
            </div>

            <div class="control-group">
                <button id="btn-hand" class="btn-ctrl" title="Raise Hand" aria-label="Raise Hand">${meetingIcon('hand')}</button>
                <button id="btn-rec" class="btn-ctrl btn-record" title="Start Recording" aria-label="Start Recording">${meetingIcon('record')}</button>
                <button id="btn-chat" class="btn-ctrl" title="Open Chat" aria-label="Open Chat">${meetingIcon('chat')}</button>
                <button id="btn-participants" class="btn-ctrl" title="View Participants" aria-label="View Participants">${meetingIcon('participants')}</button>
            </div>

            <div class="control-group">
                <button id="btn-leave" class="btn btn-leave">Leave Meeting</button>
            </div>
        `;
    }

    setMeetingConfiguration(configuration) {
        const settings = configuration || {};
        const recordingAllowed = appState.activeMeeting?.recordingEnabled !== false;
        const screenSharingAllowed = settings.allowScreenSharing !== false;
        const chatAllowed = settings.allowChat !== false;
        const btnScreen = this.container.querySelector('#btn-screen');
        const btnRec = this.container.querySelector('#btn-rec');
        const btnChat = this.container.querySelector('#btn-chat');
        btnScreen.disabled = !screenSharingAllowed;
        btnScreen.title = screenSharingAllowed ? 'Share Screen' : 'Screen sharing is disabled for this meeting';
        btnRec.disabled = !recordingAllowed;
        btnRec.title = recordingAllowed ? 'Start Recording' : 'Recording is disabled for this meeting';
        btnChat.disabled = !chatAllowed;
        btnChat.title = chatAllowed ? 'Open Chat' : 'Chat is disabled for this meeting';
    }

    setMeetingId(meetingId) {
        this.options.meetingId = meetingId;
    }

    bindEvents() {
        const btnMic = this.container.querySelector('#btn-mic');
        const btnCam = this.container.querySelector('#btn-cam');
        const btnScreen = this.container.querySelector('#btn-screen');
        const btnHand = this.container.querySelector('#btn-hand');
        const btnRec = this.container.querySelector('#btn-rec');
        const btnChat = this.container.querySelector('#btn-chat');
        const btnParticipants = this.container.querySelector('#btn-participants');
        const btnLeave = this.container.querySelector('#btn-leave');
        const setScreenShareActive = (active) => {
            btnScreen.classList.toggle('active-blue', active);
            btnScreen.setAttribute('aria-pressed', String(active));
            btnScreen.title = active ? 'Stop Sharing Screen' : 'Share Screen';
            btnScreen.setAttribute('aria-label', btnScreen.title);
        };
        const syncMediaControls = () => {
            const audioTracks = deviceManager.localStream?.getAudioTracks() || [];
            const videoTracks = deviceManager.localStream?.getVideoTracks() || [];
            const micMuted = appState.localMedia.micMuted;
            const camOff = appState.localMedia.camOff;

            btnMic.disabled = false;
            btnMic.classList.toggle('active-danger', micMuted);
            btnMic.innerHTML = meetingIcon(micMuted ? 'microphoneOff' : 'microphone');
            btnMic.title = micMuted ? 'Unmute Microphone' : 'Mute Microphone';
            btnMic.setAttribute('aria-label', btnMic.title);
            btnMic.setAttribute('aria-pressed', String(micMuted));

            btnCam.disabled = false;
            btnCam.classList.toggle('active-danger', camOff);
            btnCam.innerHTML = meetingIcon(camOff ? 'cameraOff' : 'camera');
            btnCam.title = camOff ? 'Turn Camera On' : 'Turn Camera Off';
            btnCam.setAttribute('aria-label', btnCam.title);
            btnCam.setAttribute('aria-pressed', String(camOff));
        };
        const publishMediaState = (payload) => {
            const meetingId = this.options.meetingId || appState.activeMeeting?.id;
            if (!meetingId) return;
            stompClient.send(`/app/meetings/${meetingId}/participants/state`, {
                eventType: 'PARTICIPANT_STATE_CHANGED',
                payload
            });
        };
        this.mediaDisposers.push(
            eventBus.on('LOCAL_MIC_TOGGLED', ({ micMuted }) => {
                syncMediaControls();
                publishMediaState({ microphoneMuted: micMuted });
            }),
            eventBus.on('LOCAL_CAM_TOGGLED', ({ camOff }) => {
                syncMediaControls();
                publishMediaState({ cameraOff: camOff });
            }),
            eventBus.on('LOCAL_STREAM_READY', syncMediaControls)
        );
        this.syncMediaControls = syncMediaControls;
        setScreenShareActive(appState.localMedia.screenSharing);
        syncMediaControls();
        btnMic.onclick = () => deviceManager.toggleMic();
        btnCam.onclick = () => deviceManager.toggleCam();

        btnScreen.onclick = async () => {
            if (appState.localMedia.screenSharing) {
                try {
                    await sfuMediaClient.stopScreenShare();
                } catch {
                    eventBus.emit('TOAST_MESSAGE', {
                        type: 'error',
                        text: 'Screen sharing stopped locally, but the SFU could not be notified.'
                    });
                } finally {
                    deviceManager.stopScreenShare();
                    setScreenShareActive(false);
                }
            } else {
                const stream = await deviceManager.startScreenShare();
                if (stream) {
                    try {
                        await sfuMediaClient.publishScreenShare(stream);
                        setScreenShareActive(true);
                    } catch {
                        deviceManager.stopScreenShare();
                        setScreenShareActive(false);
                        eventBus.emit('TOAST_MESSAGE', {
                            type: 'error',
                            text: 'Could not start screen sharing. Please try again.'
                        });
                    }
                }
            }
        };

        btnHand.onclick = () => {
            appState.localMedia.handRaised = !appState.localMedia.handRaised;
            btnHand.classList.toggle('active-hand', appState.localMedia.handRaised);
            btnHand.title = appState.localMedia.handRaised ? 'Lower Hand' : 'Raise Hand';
            btnHand.setAttribute('aria-label', btnHand.title);

            if (appState.activeMeeting) {
                stompClient.send(`/app/meetings/${appState.activeMeeting.id}/participants`, {
                    eventType: 'RAISE_HAND',
                    payload: { raised: appState.localMedia.handRaised }
                });
            }
        };

        btnRec.onclick = async () => {
            if (!appState.activeMeeting) return;
            const meetingId = appState.activeMeeting.id;

            if (appState.recording.isRecording) {
                try {
                    const file = await this.options.recorder.stop();
                    const recording = await apiClient.stopRecording(
                        meetingId, appState.recording.recordingId, file);
                    appState.setRecordingState(false);
                    btnRec.classList.remove('active-recording');
                    if (recording.recordingStatus === 'READY') {
                        eventBus.emit('TOAST_MESSAGE', { type: 'success', text: 'Recording stopped and saved to storage.' });
                    } else {
                        eventBus.emit('TOAST_MESSAGE', {
                            type: 'error',
                            text: 'Recording stopped, but no recording file could be saved.'
                        });
                    }
                } catch (err) {
                    eventBus.emit('TOAST_MESSAGE', { type: 'error', text: err.message || 'Failed to stop recording.' });
                }
            } else {
                try {
                    this.options.recorder.start(deviceManager.localStream);
                    const rec = await apiClient.startRecording(meetingId);
                    appState.setRecordingState(true, rec.id, rec.startedAt);
                    btnRec.classList.add('active-recording');
                    eventBus.emit('TOAST_MESSAGE', { type: 'success', text: 'Recording started.' });
                } catch (err) {
                    await this.options.recorder.discard();
                    eventBus.emit('TOAST_MESSAGE', { type: 'error', text: err.message || 'Could not start recording.' });
                }
            }
        };

        btnChat.onclick = () => {
            eventBus.emit('TOGGLE_DRAWER', { drawer: 'chat' });
        };

        btnParticipants.onclick = () => {
            eventBus.emit('TOGGLE_DRAWER', { drawer: 'participants' });
        };

        btnLeave.onclick = () => {
            if (this.options.onLeave) {
                this.options.onLeave();
            }
        };

        eventBus.on('RECORDING_STATE_CHANGED', ({ isRecording }) => {
            btnRec.classList.toggle('active-recording', isRecording);
            btnRec.title = isRecording ? 'Stop Recording' : 'Start Recording';
            btnRec.setAttribute('aria-label', btnRec.title);
        });

        eventBus.on('SCREEN_SHARE_STARTED', () => {
            setScreenShareActive(true);
        });

        eventBus.on('SCREEN_SHARE_STOPPED', () => {
            sfuMediaClient.stopScreenShare().catch(() => {
                eventBus.emit('TOAST_MESSAGE', {
                    type: 'error',
                    text: 'Screen sharing stopped locally, but the SFU could not be notified.'
                });
            });
            setScreenShareActive(false);
        });
    }

    destroy() {
        this.mediaDisposers.forEach(dispose => dispose());
        this.mediaDisposers = [];
    }
}
