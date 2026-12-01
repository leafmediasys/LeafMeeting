import { apiClient } from '../services/api-client.js';
import { stompClient } from '../services/stomp-client.js';
import { appState } from '../state/app-state.js';
import { eventBus } from '../state/event-bus.js';
import { participantDisplayName } from '../utils/participant-name.js';
import { meetingIcon } from '../utils/meeting-icons.js';

/**
 * Participants Drawer Component managing the roster, host moderation actions,
 * and the lobby waiting room queue for the host.
 */
export class ParticipantsDrawerComponent {
    constructor(container) {
        this.container = container;
        /** @type {import('../services/lobby-admit-manager.js').LobbyAdmitManager|null} */
        this.lobbyManager = null;
        this.render();
        this.bindEvents();
    }

    render() {
        this.container.className = 'side-drawer hidden';
        this.container.innerHTML = `
            <div class="drawer-header">
                <h3>Participants (<span id="participant-count">0</span>)</h3>
                <button class="btn btn-secondary btn-sm close-btn">✕</button>
            </div>
            <div class="drawer-body" id="participants-list-body">
                <!-- Lobby waiting room section (host only) -->
                <div id="lobby-waiting-section" style="display:none; margin-bottom: 1rem;">
                    <div style="display:flex; align-items:center; gap:0.4rem; margin-bottom:0.5rem;">
                        <span style="font-size:0.75rem; font-weight:600; color:var(--text-muted); text-transform:uppercase; letter-spacing:0.05em;">Waiting Room</span>
                        <span id="lobby-waiting-badge" class="badge badge-warning" style="display:none;"></span>
                    </div>
                    <div id="lobby-waiting-list" style="display: flex; flex-direction: column; gap: 0.5rem;"></div>
                    <hr style="border-color: var(--border-color); margin: 0.75rem 0 0.5rem;">
                </div>

                <div id="active-participants-list" style="display: flex; flex-direction: column; gap: 0.5rem;"></div>
            </div>
        `;
    }

    bindEvents() {
        const closeBtn = this.container.querySelector('.close-btn');

        closeBtn.onclick = () => {
            this.container.classList.add('hidden');
        };

        eventBus.on('TOGGLE_DRAWER', ({ drawer }) => {
            if (drawer === 'participants') {
                this.container.classList.toggle('hidden');
                this.refreshList();
            } else {
                this.container.classList.add('hidden');
            }
        });

        eventBus.on('OPEN_PARTICIPANTS_DRAWER', () => {
            this.container.classList.remove('hidden');
            this.refreshList();
        });

        eventBus.on('PARTICIPANTS_UPDATED', () => {
            if (!this.container.classList.contains('hidden')) {
                this.refreshList();
            }
        });

        // Lobby queue updates (host only)
        eventBus.on('LOBBY_QUEUE_UPDATED', (entries) => {
            this._renderLobbySection(entries);
        });
    }

    /**
     * Set the LobbyAdmitManager so this drawer can render waiting participants
     * and wire up admit/deny buttons.
     * @param {import('../services/lobby-admit-manager.js').LobbyAdmitManager} manager
     */
    setLobbyManager(manager) {
        this.lobbyManager = manager;
        // Render immediately with current queue state
        this._renderLobbySection(manager.queueSnapshot);
    }

    // -------------------------------------------------------------------------
    // Lobby waiting section rendering
    // -------------------------------------------------------------------------

    _renderLobbySection(entries) {
        const section = this.container.querySelector('#lobby-waiting-section');
        const list = this.container.querySelector('#lobby-waiting-list');
        const badge = this.container.querySelector('#lobby-waiting-badge');
        if (!section || !list) return;

        const isHost = this._isCurrentUserHost();
        const pendingEntries = entries.filter(entry => entry.status !== 'done');
        section.style.display = isHost && pendingEntries.length > 0 ? '' : 'none';
        list.innerHTML = '';
        if (!isHost || pendingEntries.length === 0) return;

        if (badge) {
            badge.textContent = pendingEntries.length;
            badge.style.display = '';
        }

        pendingEntries.forEach(entry => {
            const row = this._buildLobbyRow(entry);
            list.appendChild(row);
        });
    }

    _buildLobbyRow(entry) {
        const row = document.createElement('div');
        row.className = 'card';
        row.dataset.participantId = entry.participantId;
        row.style.cssText = 'padding: 0.6rem 0.75rem;';

        const isActing = entry.status === 'admitting' || entry.status === 'denying';
        const isError = entry.status === 'error';
        const initial = (entry.displayName || '?').substring(0, 1).toUpperCase();

        row.innerHTML = `
            <div style="display:flex; justify-content:space-between; align-items:center; gap:0.5rem;">
                <div style="display:flex; align-items:center; gap:0.5rem; min-width:0;">
                    <div class="avatar participant-initial"
                         style="width:28px; height:28px; font-size:0.75rem; flex-shrink:0;"></div>
                    <div style="min-width:0;">
                        <div class="participant-name"
                             style="font-weight:500; font-size:0.85rem; white-space:nowrap; overflow:hidden; text-overflow:ellipsis;"></div>
                        <div class="lobby-row-status" style="font-size:0.72rem; margin-top:1px;"></div>
                    </div>
                </div>
                <div class="lobby-row-actions" style="display:flex; gap:0.25rem; flex-shrink:0;"></div>
            </div>
        `;

        row.querySelector('.participant-initial').textContent = initial;
        row.querySelector('.participant-name').textContent = entry.displayName;

        const statusEl = row.querySelector('.lobby-row-status');
        const actionsEl = row.querySelector('.lobby-row-actions');

        if (isError) {
            statusEl.style.color = 'var(--danger-color, #ef4444)';
            statusEl.textContent = entry.errorText || 'Action failed';
        } else if (entry.status === 'admitting') {
            statusEl.style.color = 'var(--success-color, #22c55e)';
            statusEl.textContent = 'Admitting…';
        } else if (entry.status === 'denying') {
            statusEl.style.color = 'var(--text-muted)';
            statusEl.textContent = 'Denying…';
        } else {
            statusEl.style.color = 'var(--warning-color, #f59e0b)';
            statusEl.textContent = 'Waiting to join';
        }

        if (!isActing && !isError) {
            const admitBtn = document.createElement('button');
            admitBtn.className = 'btn btn-primary btn-sm';
            admitBtn.textContent = 'Admit';
            admitBtn.onclick = () => {
                if (this.lobbyManager) this.lobbyManager.admit(entry.participantId);
            };

            const denyBtn = document.createElement('button');
            denyBtn.className = 'btn btn-danger btn-sm';
            denyBtn.textContent = 'Deny';
            denyBtn.onclick = () => {
                if (this.lobbyManager) this.lobbyManager.deny(entry.participantId);
            };

            actionsEl.appendChild(admitBtn);
            actionsEl.appendChild(denyBtn);
        } else if (isActing) {
            actionsEl.innerHTML = `<span style="font-size:0.8rem; color:var(--text-muted);">…</span>`;
        }

        return row;
    }

    // -------------------------------------------------------------------------
    // Active participants list
    // -------------------------------------------------------------------------

    async refreshList() {
        if (!appState.activeMeeting) return;

        try {
            const pageResp = await apiClient.listParticipants(appState.activeMeeting.id);
            const participants = pageResp.content || [];

            const currentUserId = String(appState.currentUser?.id || '').toLowerCase();
            const isHost = currentUserId !== ''
                && String(appState.activeMeeting.hostUserId || '').toLowerCase() === currentUserId;
            const countEl = this.container.querySelector('#participant-count');
            const activeListEl = this.container.querySelector('#active-participants-list');

            const admitted = participants.filter(p => p.admissionStatus === 'ADMITTED' && p.leftAt == null);
            countEl.textContent = admitted.length;
            activeListEl.innerHTML = '';

            // Refresh the lobby section with live manager state (if any)
            if (this.lobbyManager) {
                this._renderLobbySection(this.lobbyManager.queueSnapshot);
            }

            // Render Active Participants
            admitted.forEach(p => {
                const row = document.createElement('div');
                row.className = 'card';
                row.style.padding = '0.75rem';
                const isSelf = appState.currentUser
                    && String(p.userId).toLowerCase() === String(appState.currentUser.id).toLowerCase();
                const isParticipantHost = p.participantRole === 'HOST';
                const resolvedName = participantDisplayName(p);
                const participantName = resolvedName !== 'Participant'
                    ? resolvedName
                    : (isSelf ? appState.currentUser.name : null) || 'Participant';

                row.innerHTML = `
                    <div style="display: flex; justify-content: space-between; align-items: center;">
                        <div style="display: flex; align-items: center; gap: 0.5rem;">
                            <div class="avatar participant-initial" style="width: 28px; height: 28px; font-size: 0.75rem;"></div>
                            <div>
                                <span class="participant-name" style="font-weight: 500; font-size: 0.85rem;"></span>
                                ${isParticipantHost ? '<span class="badge badge-host" style="margin-left: 0.25rem;">Host</span>' : ''}
                            </div>
                        </div>
                        ${isHost && !isSelf ? `
                            <div style="display: flex; gap: 0.25rem;">
                                <button class="btn btn-secondary btn-sm btn-mute" title="Mute Participant" aria-label="Mute Participant">${meetingIcon('volumeOff')}</button>
                                <button class="btn btn-danger btn-sm btn-kick" title="Kick Participant" aria-label="Kick Participant">${meetingIcon('close')}</button>
                            </div>
                        ` : ''}
                    </div>
                `;
                row.querySelector('.participant-initial').textContent = participantName.substring(0, 1);
                row.querySelector('.participant-name').textContent = participantName;

                if (isHost && !isSelf) {
                    row.querySelector('.btn-mute').onclick = () => {
                        stompClient.send(`/app/meetings/${appState.activeMeeting.id}/moderation`, {
                            eventType: 'MUTE_PARTICIPANT',
                            payload: { targetUserId: p.userId }
                        });
                        eventBus.emit('TOAST_MESSAGE', { type: 'info', text: 'Mute command sent.' });
                    };
                    row.querySelector('.btn-kick').onclick = () => {
                        stompClient.send(`/app/meetings/${appState.activeMeeting.id}/moderation`, {
                            eventType: 'KICK_PARTICIPANT',
                            payload: { targetUserId: p.userId }
                        });
                        eventBus.emit('TOAST_MESSAGE', { type: 'info', text: 'Kick command sent.' });
                    };
                }

                activeListEl.appendChild(row);
            });
        } catch {
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    _isCurrentUserHost() {
        const currentUserId = String(appState.currentUser?.id || '').toLowerCase();
        const hostUserId = String(appState.activeMeeting?.hostUserId || '').toLowerCase();
        return currentUserId !== '' && currentUserId === hostUserId;
    }
}
