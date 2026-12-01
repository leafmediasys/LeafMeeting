import { stompClient } from '../services/stomp-client.js';
import { apiClient } from '../services/api-client.js';
import { appState } from '../state/app-state.js';
import { eventBus } from '../state/event-bus.js';
import { participantDisplayName } from '../utils/participant-name.js';

/**
 * Chat Drawer Component managing in-meeting real-time messages and file attachments.
 */
export class ChatDrawerComponent {
    constructor(container) {
        this.container = container;
        this.render();
        this.bindEvents();
    }

    render() {
        this.container.className = 'side-drawer hidden';
        this.container.innerHTML = `
            <div class="drawer-header">
                <h3>In-Meeting Chat</h3>
                <button class="btn btn-secondary btn-sm close-btn">✕</button>
            </div>
            <div class="drawer-body" id="chat-messages-body">
                <p class="chat-meta" style="text-align: center;">Messages sent here are visible to everyone in the meeting.</p>
            </div>
            <div class="drawer-footer">
                <form id="chat-form" style="display: flex; gap: 0.5rem;">
                    <input type="text" id="chat-text-input" class="form-control" placeholder="Send a message..." autocomplete="off">
                    <button type="submit" class="btn btn-primary">Send</button>
                </form>
            </div>
        `;
    }

    bindEvents() {
        const form = this.container.querySelector('#chat-form');
        const textInput = this.container.querySelector('#chat-text-input');
        const closeBtn = this.container.querySelector('.close-btn');

        closeBtn.onclick = () => {
            this.container.classList.add('hidden');
        };

        form.onsubmit = (e) => {
            e.preventDefault();
            const text = textInput.value.trim();
            if (!text || !appState.activeMeeting) return;

            stompClient.send(`/app/meetings/${appState.activeMeeting.id}/messages`, {
                eventType: 'TEXT',
                payload: { text }
            });

            textInput.value = '';
        };

        eventBus.on('CHAT_MESSAGE_RECEIVED', (msg) => {
            this.appendMessage(msg);
        });

        eventBus.on('TOGGLE_DRAWER', ({ drawer }) => {
            if (drawer === 'chat') {
                this.container.classList.toggle('hidden');
            } else {
                this.container.classList.add('hidden');
            }
        });
    }

    appendMessage(msg) {
        const body = this.container.querySelector('#chat-messages-body');
        const msgEl = document.createElement('div');
        const senderId = String(msg.senderUserId || '').toLowerCase();
        const isSelf = appState.currentUser
            && senderId === String(appState.currentUser.id || '').toLowerCase();
        const messageText = typeof msg.content?.text === 'string'
            ? msg.content.text
            : (typeof msg.payload?.text === 'string'
                    ? msg.payload.text
                    : (typeof msg.content === 'string' ? msg.content : ''));
        const createdAt = msg.createdAt ? new Date(msg.createdAt) : null;
        const hasValidTime = createdAt && !Number.isNaN(createdAt.getTime());
        const timeLabel = hasValidTime
            ? createdAt.toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' })
            : '';
        const participant = appState.participants.get(senderId)
            || Array.from(appState.participants.values()).find(candidate =>
                String(candidate.userId || '').toLowerCase() === senderId);
        const senderName = participantDisplayName({
            userName: msg.senderName,
            name: participantDisplayName(participant),
            username: appState.currentUser
                && String(appState.currentUser.id).toLowerCase() === senderId
                ? appState.currentUser.name
                : null
        });

        msgEl.className = `chat-msg ${isSelf ? 'self' : 'other'}`;
        const senderLabel = isSelf ? 'You' : senderName;

        msgEl.innerHTML = `
            <div class="chat-meta">
                <span>${this.escapeHtml(senderLabel)}</span>
                ${hasValidTime ? `<time class="chat-time" datetime="${createdAt.toISOString()}">${this.escapeHtml(timeLabel)}</time>` : ''}
            </div>
            <div class="chat-bubble">${this.escapeHtml(messageText)}</div>
        `;

        body.appendChild(msgEl);
        body.scrollTop = body.scrollHeight;
    }

    escapeHtml(text) {
        const div = document.createElement('div');
        div.textContent = text;
        return div.innerHTML;
    }
}
