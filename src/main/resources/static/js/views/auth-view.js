import { apiClient } from '../services/api-client.js';
import { eventBus } from '../state/event-bus.js';

/**
 * Authentication View Controller managing Login and Signup.
 */
export class AuthView {
    constructor(container) {
        this.container = container;
        this.currentTab = 'login';
    }

    mount() {
        this.render();
        this.bindEvents();
    }

    render() {
        this.container.innerHTML = `
            <div class="centered-page auth-page" style="flex: 1; display: flex; align-items: center; justify-content: center; padding: 1.5rem;">
                <div class="card" style="width: 100%; max-width: 440px;">
                    <div style="text-align: center; margin-bottom: 1.5rem;">
                        <img class="auth-brand-logo" src="img/leaf-logo.svg" alt="Leaf Meeting">
                        <h2 style="margin-top: 0.5rem;">Leaf Meeting</h2>
                        <p>Enterprise Video Conferencing and Meeting</p>
                    </div>

                    <div class="tabs auth-tabs">
                        <button class="tab-btn ${this.currentTab === 'login' ? 'active' : ''}" data-tab="login">Login</button>
                        <button class="tab-btn ${this.currentTab === 'register' ? 'active' : ''}" data-tab="register">Sign Up</button>
                    </div>

                    <div class="auth-panels">
                    <div id="tab-login" class="auth-tab-panel" style="display: ${this.currentTab === 'login' ? 'block' : 'none'};">
                        <form id="form-login">
                            <div class="form-group">
                                <label class="form-label">Email or Username</label>
                                <input type="text" id="login-identifier" class="form-control" required placeholder="name@example.com">
                            </div>
                            <div class="form-group">
                                <label class="form-label">Password</label>
                                <input type="password" id="login-password" class="form-control" required placeholder="••••••••">
                            </div>
                            <button type="submit" class="btn btn-primary" style="width: 100%; margin-top: 0.5rem;">Sign In</button>
                        </form>
                    </div>

                    <div id="tab-register" class="auth-tab-panel" style="display: ${this.currentTab === 'register' ? 'block' : 'none'};">
                        <form id="form-register">
                            <div class="form-group">
                                <label class="form-label">Full Name</label>
                                <input type="text" id="reg-name" class="form-control" required placeholder="John Doe">
                            </div>
                            <div class="form-group">
                                <label class="form-label">Email Address</label>
                                <input type="email" id="reg-email" class="form-control" required placeholder="john@example.com">
                            </div>
                            <div class="form-group">
                                <label class="form-label">Password (Min 8 chars)</label>
                                <input type="password" id="reg-password" class="form-control" required minlength="8" placeholder="••••••••">
                            </div>
                            <div class="form-group">
                                <label class="form-label">Phone & Country (Optional)</label>
                                <div style="display: flex; gap: 0.5rem;">
                                    <input type="text" id="reg-country" class="form-control" placeholder="+1" style="width: 30%;">
                                    <input type="text" id="reg-phone" class="form-control" placeholder="555-0199" style="width: 70%;">
                                </div>
                            </div>
                            <p style="font-size: 0.75rem; color: var(--text-muted); margin-bottom: 0.75rem;">
                                ℹ️ Your username will be automatically generated with your name and a unique hash.
                            </p>
                            <button type="submit" class="btn btn-primary" style="width: 100%;">Create Account</button>
                        </form>
                    </div>
                    </div>

                    <p style="font-size: 0.875rem; text-align: center; margin-top: 1rem;">
                        Need to verify your email? <a href="#/verify">Enter your verification code</a>
                    </p>
                </div>
            </div>
        `;
    }

    bindEvents() {
        const tabBtns = this.container.querySelectorAll('.tab-btn');
        tabBtns.forEach(btn => {
            btn.onclick = () => {
                const nextTab = btn.getAttribute('data-tab');
                if (nextTab === this.currentTab) return;
                this.currentTab = nextTab;
                tabBtns.forEach(tab => tab.classList.toggle('active', tab === btn));
                const loginPanel = this.container.querySelector('#tab-login');
                const registerPanel = this.container.querySelector('#tab-register');
                loginPanel.style.display = this.currentTab === 'login' ? 'block' : 'none';
                registerPanel.style.display = this.currentTab === 'register' ? 'block' : 'none';
            };
        });

        const formLogin = this.container.querySelector('#form-login');
        if (formLogin) {
            formLogin.onsubmit = async (e) => {
                e.preventDefault();
                const id = this.container.querySelector('#login-identifier').value.trim();
                const pass = this.container.querySelector('#login-password').value;
                try {
                    await apiClient.login(id, pass);
                    eventBus.emit('TOAST_MESSAGE', { type: 'success', text: 'Welcome back!' });
                    window.location.hash = '#/home';
                } catch (err) {
                    eventBus.emit('TOAST_MESSAGE', { type: 'error', text: err.message || 'Login failed. Check your credentials.' });
                }
            };
        }

        const formReg = this.container.querySelector('#form-register');
        if (formReg) {
            formReg.onsubmit = async (e) => {
                e.preventDefault();
                const name = this.container.querySelector('#reg-name').value.trim();
                const email = this.container.querySelector('#reg-email').value.trim();
                const pass = this.container.querySelector('#reg-password').value;
                const phone = this.container.querySelector('#reg-phone').value.trim() || null;
                const country = this.container.querySelector('#reg-country').value.trim() || null;

                try {
                    const resp = await apiClient.register(name, email, pass, phone, country);
                    if (resp.emailVerified) {
                        // Email verification disabled server-side — go straight to login
                        eventBus.emit('TOAST_MESSAGE', {
                            type: 'success',
                            text: `Account created as @${resp.username}! You can now log in.`
                        });
                        this.currentTab = 'login';
                    } else {
                        // Email verification required — continue on the standalone page.
                        eventBus.emit('TOAST_MESSAGE', {
                            type: 'success',
                            text: `Account created as @${resp.username}! Please check your email to verify.`
                        });
                        window.location.hash = '#/verify';
                        return;
                    }
                    this.render();
                    this.bindEvents();
                } catch (err) {
                    eventBus.emit('TOAST_MESSAGE', { type: 'error', text: err.message || 'Registration failed.' });
                }
            };
        }

    }

    destroy() {
        this.container.innerHTML = '';
    }
}
