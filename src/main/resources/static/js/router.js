import { appState } from './state/app-state.js';
import { AuthView } from './views/auth-view.js';
import { VerifyEmailView } from './views/verify-email-view.js';
import { HomeView } from './views/home-view.js';
import { GreenRoomView } from './views/green-room-view.js';
import { ConferenceView } from './views/conference-view.js';
import { AdminView } from './views/admin-view.js';

/**
 * Client-Side Hash Router matching routes to View Controller classes.
 */
export class Router {
    constructor(appContainer) {
        this.container = appContainer;
        this.currentView = null;
        this.routes = [
            { pattern: /^#\/login$/, viewClass: AuthView },
            { pattern: /^#\/verify$/, viewClass: VerifyEmailView },
            { pattern: /^#\/home$/, viewClass: HomeView, requiresAuth: true },
            { pattern: /^#\/meetings$/, viewClass: HomeView, requiresAuth: true, params: ['meetings'] },
            { pattern: /^#\/meet\/([^/]+)\/lobby$/, viewClass: GreenRoomView, requiresAuth: true },
            { pattern: /^#\/meet\/([^/]+)$/, viewClass: ConferenceView, requiresAuth: true },
            { pattern: /^#\/admin$/, viewClass: AdminView, requiresAuth: true }
        ];

        window.addEventListener('hashchange', () => this.handleRoute());
    }

    start() {
        if (!window.location.hash) {
            window.location.hash = appState.token ? '#/home' : '#/login';
        } else {
            this.handleRoute();
        }
    }

    handleRoute() {
        const hash = window.location.hash || '#/login';
        const lightPages = hash === '#/home' || hash === '#/meetings' || hash === '#/login';
        document.body.classList.toggle('theme-light', lightPages);
        document.body.classList.toggle('theme-dark', !lightPages);

        for (const route of this.routes) {
            const match = hash.match(route.pattern);
            if (match) {
                if (route.requiresAuth && !appState.token) {
                    window.location.hash = '#/login';
                    return;
                }

                if (this.currentView && typeof this.currentView.destroy === 'function') {
                    this.currentView.destroy();
                }

                // Pass matched URL parameters (e.g. meetingId) into the View constructor
                const params = route.params || match.slice(1);
                this.currentView = new route.viewClass(this.container, ...params);
                this.currentView.mount();
                return;
            }
        }

        // Fallback route
        window.location.hash = appState.token ? '#/home' : '#/login';
    }
}
