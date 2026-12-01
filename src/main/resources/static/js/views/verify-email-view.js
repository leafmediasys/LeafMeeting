import { apiClient } from '../services/api-client.js';
import { eventBus } from '../state/event-bus.js';

/**
 * Standalone email verification page.
 */
export class VerifyEmailView {
    constructor(container) {
        this.container = container;
    }

    mount() {
        this.container.innerHTML = `
            <div class="centered-page" style="flex: 1; display: flex; align-items: center; justify-content: center; padding: 1.5rem;">
                <div class="card" style="width: 100%; max-width: 440px;">
                    <div style="text-align: center; margin-bottom: 1.5rem;">
                        <img class="auth-brand-logo" src="img/leaf-logo.svg" alt="Leaf Meeting">
                        <h2 style="margin-top: 0.5rem;">Verify Your Email</h2>
                        <p>Enter the verification code sent to your email address.</p>
                    </div>
                    <form id="form-verify">
                        <div class="form-group">
                            <label class="form-label" for="verify-token">Verification Code</label>
                            <input type="text" id="verify-token" class="form-control" required autocomplete="one-time-code" placeholder="Enter code from email">
                        </div>
                        <button type="submit" class="btn btn-success" style="width: 100%; margin-top: 0.5rem;">Verify &amp; Activate</button>
                    </form>
                    <p style="font-size: 0.875rem; text-align: center; margin-top: 1rem;">
                        <a href="#/login">Back to login</a>
                    </p>
                </div>
            </div>
        `;

        this.container.querySelector('#form-verify').onsubmit = async (event) => {
            event.preventDefault();
            const token = this.container.querySelector('#verify-token').value.trim();
            try {
                await apiClient.verifyEmail(token);
                eventBus.emit('TOAST_MESSAGE', {
                    type: 'success',
                    text: 'Email successfully verified! You may now log in.'
                });
                window.location.hash = '#/login';
            } catch (err) {
                eventBus.emit('TOAST_MESSAGE', {
                    type: 'error',
                    text: err.message || 'Verification code invalid or expired.'
                });
            }
        };
    }

    destroy() {
        this.container.innerHTML = '';
    }
}
