import { appState } from '../state/app-state.js';
import { eventBus } from '../state/event-bus.js';

/**
 * Pure ES6 STOMP over WebSocket Client.
 * Zero external libraries needed; parses and builds standard STOMP 1.1/1.2 frames.
 */
export class StompSignalingClient {
    constructor() {
        this.ws = null;
        this.connected = false;
        this.subCounter = 0;
        this.subscriptions = new Map(); // subId -> { destination, callback }
        this.heartbeatTimer = null;
        this.reconnectTimer = null;
        this.reconnectAttempts = 0;
        this.reconnectEnabled = false;
        this.connectPromise = null;
    }

    connect() {
        this.reconnectEnabled = true;
        if (this.ws && this.ws.readyState === WebSocket.OPEN) {
            return Promise.resolve();
        }
        if (this.connectPromise) return this.connectPromise;
        if (this.reconnectTimer) {
            clearTimeout(this.reconnectTimer);
            this.reconnectTimer = null;
        }

        this.connectPromise = new Promise((resolve, reject) => {
            const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
            const host = window.location.host;
            const token = appState.token;
            const wsUrl = `${protocol}//${host}/ws?token=${encodeURIComponent(token || '')}`;

            const ws = new WebSocket(wsUrl);
            this.ws = ws;

            ws.onopen = () => {
                this.sendFrame('CONNECT', {
                    'accept-version': '1.1,1.2',
                    'host': window.location.hostname,
                    'heart-beat': '10000,10000'
                });
            };

            ws.onmessage = (event) => {
                this.handleIncomingData(event.data, resolve, reject);
            };

            ws.onerror = (error) => {
                eventBus.emit('STOMP_ERROR', error);
                reject(error);
            };

            ws.onclose = () => {
                if (this.ws !== ws) return;
                this.ws = null;
                this.connected = false;
                this.stopHeartbeat();
                eventBus.emit('STOMP_DISCONNECTED');
                reject(new Error('STOMP WebSocket closed before the connection was established'));
                this.scheduleReconnect();
            };
        }).finally(() => {
            this.connectPromise = null;
        });
        return this.connectPromise;
    }

    disconnect() {
        this.reconnectEnabled = false;
        if (this.reconnectTimer) {
            clearTimeout(this.reconnectTimer);
            this.reconnectTimer = null;
        }
        this.stopHeartbeat();
        if (this.ws) {
            if (this.connected) {
                this.sendFrame('DISCONNECT', {});
            }
            const ws = this.ws;
            this.ws = null;
            ws.close();
        }
        this.connected = false;
        this.subscriptions.clear();
    }

    subscribe(destination, callback) {
        const subId = 'sub-' + (++this.subCounter);
        this.subscriptions.set(subId, { destination, callback });

        if (this.connected) {
            this.sendFrame('SUBSCRIBE', {
                id: subId,
                destination: destination
            });
        }

        return () => {
            this.unsubscribe(subId);
        };
    }

    unsubscribe(subId) {
        if (this.subscriptions.has(subId)) {
            this.subscriptions.delete(subId);
            if (this.connected) {
                this.sendFrame('UNSUBSCRIBE', { id: subId });
            }
        }
    }

    send(destination, body = {}, headers = {}) {
        if (!this.connected) {
            return;
        }
        const payload = typeof body === 'string' ? body : JSON.stringify(body);
        this.sendFrame('SEND', {
            destination: destination,
            'content-type': 'application/json',
            ...headers
        }, payload);
    }

    sendFrame(command, headers, body = '') {
        if (!this.ws || this.ws.readyState !== WebSocket.OPEN) return;

        let frame = command + '\n';
        for (const [key, val] of Object.entries(headers)) {
            frame += `${key}:${val}\n`;
        }
        frame += '\n' + body + '\0';
        this.ws.send(frame);
    }

    handleIncomingData(data, connectResolve, connectReject) {
        // Handle heartbeats (newline bytes)
        if (data === '\n' || data === '\r\n') return;

        const frames = data.split('\0');
        for (const rawFrame of frames) {
            if (!rawFrame.trim()) continue;
            this.parseFrame(rawFrame, connectResolve, connectReject);
        }
    }

    parseFrame(raw, connectResolve, connectReject) {
        const lines = raw.split('\n');
        const command = lines[0].trim();
        const headers = {};
        let bodyIdx = -1;

        for (let i = 1; i < lines.length; i++) {
            const line = lines[i];
            if (line === '' || line === '\r') {
                bodyIdx = i + 1;
                break;
            }
            const colon = line.indexOf(':');
            if (colon > 0) {
                const k = line.substring(0, colon).trim();
                const v = line.substring(colon + 1).trim();
                headers[k] = v;
            }
        }

        const body = bodyIdx > -1 ? lines.slice(bodyIdx).join('\n') : '';

        if (command === 'CONNECTED') {
            this.connected = true;
            this.reconnectAttempts = 0;
            this.startHeartbeat();
            // Re-register any pending subscriptions
            this.subscriptions.forEach((sub, id) => {
                this.sendFrame('SUBSCRIBE', { id, destination: sub.destination });
            });
            eventBus.emit('STOMP_CONNECTED');
            if (connectResolve) connectResolve();
        } else if (command === 'MESSAGE') {
            const subId = headers['subscription'];
            let parsedBody;
            try {
                parsedBody = JSON.parse(body);
            } catch {
                parsedBody = body;
            }

            const sub = this.subscriptions.get(subId);
            if (sub && sub.callback) {
                sub.callback(parsedBody, headers);
            }
            eventBus.emit('STOMP_MESSAGE', { destination: headers['destination'], payload: parsedBody });
        } else if (command === 'ERROR') {
            eventBus.emit('STOMP_ERROR', { headers, body });
            if (connectReject) connectReject(new Error(headers['message'] || 'STOMP connection error'));
        }
    }

    startHeartbeat() {
        this.stopHeartbeat();
        this.heartbeatTimer = setInterval(() => {
            if (this.ws && this.ws.readyState === WebSocket.OPEN) {
                this.ws.send('\n');
            }
        }, 10000);
    }

    stopHeartbeat() {
        if (this.heartbeatTimer) {
            clearInterval(this.heartbeatTimer);
            this.heartbeatTimer = null;
        }
    }

    scheduleReconnect() {
        if (!this.reconnectEnabled || this.reconnectTimer) return;
        const delay = Math.min(1000 * (2 ** this.reconnectAttempts), 15000);
        this.reconnectAttempts++;
        this.reconnectTimer = setTimeout(() => {
            this.reconnectTimer = null;
            this.connect().catch(() => {});
        }, delay);
    }
}

export const stompClient = new StompSignalingClient();
