import { apiClient } from './api-client.js';
import { stompClient } from './stomp-client.js';
import { appState } from '../state/app-state.js';
import { eventBus } from '../state/event-bus.js';

/**
 * LobbyAdmitManager
 *
 * Manages the host-side lobby waiting room state for a single live meeting.
 *
 * Responsibilities:
 *  - Subscribes to `/user/queue/meetings/{id}/lobby` to receive PARTICIPANT_WAITING events
 *    targeted only at the host.
 *  - Tracks waiting participants in a Map (participantId → participant data).
 *  - De-duplicates: when the same user sends a fresh request (after a reload), the previous
 *    pending card is cancelled and replaced with the new one — avoiding ambiguity.
 *  - Admits or denies via REST API; handles errors by updating the notification then removing it.
 *  - Emits `LOBBY_QUEUE_UPDATED` on the eventBus so both the participants drawer and the
 *    page-level toast area can re-render independently.
 *  - Shows a bottom-right action toast AND a drawer entry — neither blocks other UI.
 */
export class LobbyAdmitManager {
    constructor(meetingId) {
        this.meetingId = meetingId;
        /** @type {Map<string, WaitingEntry>} keyed by participantId (UUID string) */
        this.queue = new Map();
        /**
         * Secondary index: userId → participantId, so a fresh join replaces the stale one.
         * @type {Map<string, string>}
         */
        this.userIndex = new Map();
        this._stompUnsub = null;
        this._stompReconnectDisposer = null;
    }

    /**
     * @typedef {Object} WaitingEntry
     * @property {string} participantId
     * @property {string|null} userId
     * @property {string} displayName
     * @property {'pending'|'admitting'|'denying'|'done'|'error'} status
     * @property {string|null} errorText
     * @property {number} requestedAt  — epoch ms of latest join request
     */

    // -------------------------------------------------------------------------
    // Lifecycle
    // -------------------------------------------------------------------------

    start() {
        this._subscribe();
    }

    destroy() {
        if (this._stompUnsub) { this._stompUnsub(); this._stompUnsub = null; }
        this.queue.clear();
        this.userIndex.clear();
    }

    // -------------------------------------------------------------------------
    // Subscription
    // -------------------------------------------------------------------------

    _subscribe() {
        if (this._stompUnsub) return;

        // stompClient.subscribe() queues the subscription if not yet connected
        // and automatically re-subscribes on reconnect.
        this._stompUnsub = stompClient.subscribe(
            `/user/queue/meetings/${this.meetingId}/lobby`,
            (event) => this._handleLobbyEvent(event)
        );
    }

    // -------------------------------------------------------------------------
    // Event handler
    // -------------------------------------------------------------------------

    _handleLobbyEvent(event) {
        if (!event || event.eventType !== 'PARTICIPANT_WAITING') return;

        const participant = event.payload?.participant;
        if (!participant?.id) return;

        // Guard: only the host should process this, but double-check in case
        // the STOMP user-queue gets delivered by mistake to a non-host.
        const currentUserId = String(appState.currentUser?.id || '').toLowerCase();
        const hostUserId = String(appState.activeMeeting?.hostUserId || '').toLowerCase();
        if (!currentUserId || currentUserId !== hostUserId) return;

        const participantId = String(participant.id);
        const userId = participant.userId ? String(participant.userId) : null;
        const displayName = participant.userName || participant.displayName || participant.name || 'Participant';

        // De-duplicate: if this user has a previous pending request, cancel it first
        if (userId && this.userIndex.has(userId)) {
            const prevParticipantId = this.userIndex.get(userId);
            this.queue.delete(prevParticipantId);
            eventBus.emit('LOBBY_ENTRY_CANCELLED', { participantId: prevParticipantId });
        }

        /** @type {WaitingEntry} */
        const entry = {
            participantId,
            userId,
            displayName,
            status: 'pending',
            errorText: null,
            requestedAt: Date.now()
        };

        this.queue.set(participantId, entry);
        if (userId) this.userIndex.set(userId, participantId);

        eventBus.emit('LOBBY_QUEUE_UPDATED', this._snapshot());
        eventBus.emit('LOBBY_ENTRY_ADDED', { entry: { ...entry } });
        eventBus.emit('LOBBY_REQUEST_RECEIVED', { entry: { ...entry } });
    }

    // -------------------------------------------------------------------------
    // Host actions
    // -------------------------------------------------------------------------

    /**
     * Admit a waiting participant.
     * Updates the entry status optimistically; on error marks it failed then removes it.
     */
    async admit(participantId) {
        const entry = this.queue.get(participantId);
        if (!entry || entry.status !== 'pending') return;

        entry.status = 'admitting';
        eventBus.emit('LOBBY_QUEUE_UPDATED', this._snapshot());
        eventBus.emit('LOBBY_ENTRY_UPDATED', { entry: { ...entry } });

        try {
            await apiClient.admitParticipant(this.meetingId, participantId);
            // On success: remove from queue; the PARTICIPANT_ADMITTED broadcast on /topic
            // will refresh the participants list automatically.
            this._removeEntry(participantId);
        } catch (err) {
            const errorText = err?.message || 'Failed to admit participant.';
            entry.status = 'error';
            entry.errorText = errorText;
            eventBus.emit('LOBBY_QUEUE_UPDATED', this._snapshot());
            eventBus.emit('LOBBY_ENTRY_UPDATED', { entry: { ...entry } });
            // Remove the failed card after a short delay so the host sees the error
            setTimeout(() => this._removeEntry(participantId), 3500);
        }
    }

    /**
     * Deny a waiting participant.
     * Same optimistic/error pattern as admit.
     */
    async deny(participantId) {
        const entry = this.queue.get(participantId);
        if (!entry || entry.status !== 'pending') return;

        entry.status = 'denying';
        eventBus.emit('LOBBY_QUEUE_UPDATED', this._snapshot());
        eventBus.emit('LOBBY_ENTRY_UPDATED', { entry: { ...entry } });

        try {
            await apiClient.denyParticipant(this.meetingId, participantId);
            this._removeEntry(participantId);
        } catch (err) {
            const errorText = err?.message || 'Failed to deny participant.';
            entry.status = 'error';
            entry.errorText = errorText;
            eventBus.emit('LOBBY_QUEUE_UPDATED', this._snapshot());
            eventBus.emit('LOBBY_ENTRY_UPDATED', { entry: { ...entry } });
            setTimeout(() => this._removeEntry(participantId), 3500);
        }
    }

    // -------------------------------------------------------------------------
    // Internal helpers
    // -------------------------------------------------------------------------

    /**
     * Seeds waiting participants from an API participants list (e.g. when host
     * joins or reloads while participants are already waiting).
     */
    syncWaitingParticipants(participants = []) {
        const currentUserId = String(appState.currentUser?.id || '').toLowerCase();
        const hostUserId = String(appState.activeMeeting?.hostUserId || '').toLowerCase();
        if (!currentUserId || currentUserId !== hostUserId) return;

        let changed = false;
        const activeWaitingIds = new Set();

        for (const p of participants) {
            if (p.admissionStatus !== 'WAITING' || p.leftAt != null || !p.id) continue;
            const participantId = String(p.id);
            activeWaitingIds.add(participantId);

            if (!this.queue.has(participantId)) {
                const userId = p.userId ? String(p.userId) : null;
                const displayName = p.userName || p.displayName || p.name || 'Participant';
                const entry = {
                    participantId,
                    userId,
                    displayName,
                    status: 'pending',
                    errorText: null,
                    requestedAt: Date.now()
                };
                this.queue.set(participantId, entry);
                if (userId) this.userIndex.set(userId, participantId);
                eventBus.emit('LOBBY_ENTRY_ADDED', { entry: { ...entry } });
                changed = true;
            }
        }

        // Remove any pending entries that are no longer WAITING (e.g. admitted/denied elsewhere)
        for (const [participantId, entry] of this.queue.entries()) {
            if (entry.status === 'pending' && !activeWaitingIds.has(participantId)) {
                if (entry.userId) this.userIndex.delete(entry.userId);
                this.queue.delete(participantId);
                eventBus.emit('LOBBY_ENTRY_REMOVED', { participantId });
                changed = true;
            }
        }

        if (changed) {
            eventBus.emit('LOBBY_QUEUE_UPDATED', this._snapshot());
        }
    }

    _removeEntry(participantId) {
        const entry = this.queue.get(participantId);
        if (!entry) return;
        if (entry.userId) this.userIndex.delete(entry.userId);
        this.queue.delete(participantId);
        eventBus.emit('LOBBY_QUEUE_UPDATED', this._snapshot());
        eventBus.emit('LOBBY_ENTRY_REMOVED', { participantId });
    }

    /** Returns a plain-array snapshot of the current queue for rendering */
    _snapshot() {
        return Array.from(this.queue.values()).map(e => ({ ...e }));
    }

    get queueSnapshot() {
        return this._snapshot();
    }
}
