import { appState } from './state/app-state.js';
import { eventBus } from './state/event-bus.js';
import { apiClient } from './services/api-client.js';
import { Router } from './router.js';

/**
 * Application Entry Point.
 */
class Application {
    constructor() {
        this.appContainer = document.getElementById('app');
        this.toastContainer = document.getElementById('toast-container');
        this.router = new Router(this.appContainer);
    }

    async init() {
        this.setupToastNotifications();

        if (appState.token) {
            try {
                await apiClient.loadCurrentUser();
            } catch {
                appState.clearAuth();
            }
        }

        this.router.start();
    }

    setupToastNotifications() {
        eventBus.on('TOAST_MESSAGE', ({ type = 'info', text, duration = 4000 }) => {
            const toast = document.createElement('div');
            toast.className = `toast toast-${type}`;
            toast.innerHTML = `
                <span>${text}</span>
                <button style="background: none; border: none; color: inherit; cursor: pointer; font-size: 1rem; opacity: 0.7;">✕</button>
            `;

            toast.querySelector('button').onclick = () => toast.remove();
            this.toastContainer.appendChild(toast);

            setTimeout(() => {
                toast.style.animation = 'fadeOut 0.3s forwards';
                setTimeout(() => toast.remove(), 300);
            }, duration);
        });
    }
}

document.addEventListener('DOMContentLoaded', () => {
    const app = new Application();
    app.init();
});
