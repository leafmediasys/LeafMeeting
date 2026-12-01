import { eventBus } from './event-bus.js';

/**
 * Singleton reactive state store holding application, session, user, and media state.
 */
class AppState {
    constructor() {
        this.reset();
    }

    reset() {
        this.token = localStorage.getItem('meet_access_token') || null;
        this.refreshToken = localStorage.getItem('meet_refresh_token') || null;
        this.currentUser = null;

        this.activeMeeting = null; // MeetingResponse
        this.activeSessionId = null;
        this.sfuSession = null;    // { sfuRoomId, sfuEndpoint, peerId }
        this.participants = new Map(); // participantId -> ParticipantResponse
        this.peers = new Map();        // peerId -> { stream, participant, isAudioMuted, isVideoMuted }

        this.localMedia = {
            micMuted: false,
            camOff: false,
            screenSharing: false,
            handRaised: false,
            audioDeviceId: null,
            videoDeviceId: null
        };

        this.recording = {
            isRecording: false,
            recordingId: null,
            startedAt: null
        };

        this.chatMessages = [];
    }

    setTokens(accessToken, refreshToken) {
        this.token = accessToken;
        if (accessToken) {
            localStorage.setItem('meet_access_token', accessToken);
        } else {
            localStorage.removeItem('meet_access_token');
        }

        if (refreshToken) {
            this.refreshToken = refreshToken;
            localStorage.setItem('meet_refresh_token', refreshToken);
        } else if (refreshToken === null) {
            this.refreshToken = null;
            localStorage.removeItem('meet_refresh_token');
        }
        eventBus.emit('AUTH_STATE_CHANGED', { isAuthenticated: !!this.token });
    }

    clearAuth() {
        this.setTokens(null, null);
        this.currentUser = null;
        eventBus.emit('AUTH_STATE_CHANGED', { isAuthenticated: false });
    }

    setCurrentUser(user) {
        this.currentUser = user;
        eventBus.emit('USER_UPDATED', user);
    }

    setMeeting(meeting, sessionId, sfuSession) {
        this.activeMeeting = meeting;
        this.activeSessionId = sessionId;
        this.sfuSession = sfuSession;
        eventBus.emit('MEETING_UPDATED', { meeting, sessionId, sfuSession });
    }

    updateParticipant(participant) {
        if (participant?.leftAt) {
            this.removeParticipant(participant.id || participant.userId);
            return;
        }
        if (participant?.id) {
            const participantId = String(participant.id);
            this.participants.set(participantId, participant);
            this.participants.set(participantId.toLowerCase(), participant);
        }
        if (participant?.userId) {
            const userId = String(participant.userId);
            this.participants.set(userId, participant);
            this.participants.set(userId.toLowerCase(), participant);
        }
        eventBus.emit('PARTICIPANTS_UPDATED', Array.from(this.participants.values()));
    }

    removeParticipant(participantId) {
        const participant = participantId && typeof participantId === 'object'
            ? participantId
            : null;
        const ids = new Set();

        if (participant?.id) ids.add(String(participant.id));
        if (participant?.userId) ids.add(String(participant.userId));
        if (!participant && participantId != null) ids.add(String(participantId));

        for (const [key, value] of this.participants.entries()) {
            if (ids.has(key)) {
                if (value?.id) ids.add(String(value.id));
                if (value?.userId) ids.add(String(value.userId));
            }
        }
        for (const id of ids) {
            this.participants.delete(id);
            this.participants.delete(id.toLowerCase());
        }
        eventBus.emit('PARTICIPANTS_UPDATED', Array.from(this.participants.values()));
    }

    setRecordingState(isRecording, recordingId = null, startedAt = null) {
        this.recording = { isRecording, recordingId, startedAt };
        eventBus.emit('RECORDING_STATE_CHANGED', this.recording);
    }

    addChatMessage(msg) {
        this.chatMessages.push(msg);
        eventBus.emit('CHAT_MESSAGE_RECEIVED', msg);
    }
}

export const appState = new AppState();
