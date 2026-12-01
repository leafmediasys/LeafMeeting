import { appState } from '../state/app-state.js';
import { eventBus } from '../state/event-bus.js';

/**
 * REST API Client wrapping standard window.fetch with automatic Bearer token
 * attachment, transparent 401 refresh token rotation, and error handling.
 */
export class ApiClient {
    constructor(baseUrl = '') {
        this.baseUrl = baseUrl;
        this.isRefreshing = false;
        this.refreshSubscribers = [];
        this.refreshedToken = null;
    }

    async request(path, options = {}) {
        const { _authRetried = false, ...fetchOptions } = options;
        const url = this.baseUrl + path;
        const headers = { ...(fetchOptions.headers || {}) };

        if (appState.token && !headers['Authorization']) {
            headers['Authorization'] = `Bearer ${appState.token}`;
        }

        if (!(fetchOptions.body instanceof FormData) && !headers['Content-Type']) {
            headers['Content-Type'] = 'application/json';
        }

        const config = { ...fetchOptions, headers };

        try {
            const response = await fetch(url, config);

            // Handle 401 Unauthorized -> Refresh Token Rotation
            if (response.status === 401
                    && !_authRetried
                    && !path.includes('/auth/login')
                    && !path.includes('/auth/refresh')) {
                const authorization = headers['Authorization'] || headers.authorization || '';
                const rejectedAccessToken = authorization.startsWith('Bearer ')
                    ? authorization.substring('Bearer '.length)
                    : null;
                return this.handleUnauthorized(path, fetchOptions, rejectedAccessToken);
            }

            if (!response.ok) {
                let errorData;
                try {
                    errorData = await response.json();
                } catch {
                    errorData = { code: 'HTTP_ERROR', message: `Request failed with status ${response.status}` };
                }
                throw errorData;
            }

            if (response.status === 204) {
                return null;
            }

            const contentType = response.headers.get('content-type');
            if (contentType && contentType.includes('application/json')) {
                return await response.json();
            }
            return await response.text();
        } catch (error) {
            throw error;
        }
    }

    async handleUnauthorized(path, options, rejectedAccessToken) {
        options = { ...options, headers: { ...(options.headers || {}) } };
        const latestAccessToken = localStorage.getItem('meet_access_token');
        if (latestAccessToken && rejectedAccessToken && latestAccessToken !== rejectedAccessToken) {
            appState.setTokens(latestAccessToken, localStorage.getItem('meet_refresh_token'));
            const retryOptions = {
                ...options,
                _authRetried: true,
                headers: { ...(options.headers || {}) }
            };
            retryOptions.headers.Authorization = 'Bearer ' + latestAccessToken;
            return this.request(path, retryOptions);
        }

        if (!appState.refreshToken) {
            appState.clearAuth();
            if (!this.isPublicMeetingLobby()) {
                window.location.hash = '#/login';
            }
            throw { code: 'UNAUTHORIZED', message: 'Session expired' };
        }

        if (!this.isRefreshing) {
            this.isRefreshing = true;
            this.refreshedToken = null;
            try {
                const newTokens = await this.refreshToken(appState.refreshToken);
                if (!newTokens || !newTokens.accessToken || !newTokens.refreshToken) {
                    throw { code: 'INVALID_REFRESH_RESPONSE', message: 'Token refresh returned an invalid response' };
                }
                appState.setTokens(newTokens.accessToken, newTokens.refreshToken);
                this.isRefreshing = false;
                this.onRefreshed(newTokens.accessToken);
            } catch (err) {
                this.isRefreshing = false;
                this.onRefreshFailed(err);
                appState.clearAuth();
                if (!this.isPublicMeetingLobby()) {
                    window.location.hash = '#/login';
                }
                throw err;
            }
        }

        return new Promise((resolve, reject) => {
            this.subscribeTokenRefresh((token, error) => {
                if (error) {
                    reject(error);
                    return;
                }
                options._authRetried = true;
                options.headers = options.headers || {};
                options.headers['Authorization'] = `Bearer ${token}`;
                resolve(this.request(path, options));
            });
        });
    }

    isPublicMeetingLobby() {
        return /^#\/room\/[^/]+\/lobby$/.test(window.location.hash);
    }

    subscribeTokenRefresh(cb) {
        if (this.refreshedToken) {
            cb(this.refreshedToken);
            return;
        }
        this.refreshSubscribers.push(cb);
    }

    onRefreshed(token) {
        this.refreshedToken = token;
        this.refreshSubscribers.forEach((cb) => cb(token));
        this.refreshSubscribers = [];
    }

    onRefreshFailed(error) {
        const subscribers = this.refreshSubscribers;
        this.refreshSubscribers = [];
        subscribers.forEach((cb) => cb(null, error));
    }

    // -------------------------------------------------------------------------
    // Auth Endpoints
    // -------------------------------------------------------------------------

    async login(emailOrUsername, password) {
        const resp = await this.request('/api/v1/auth/login', {
            method: 'POST',
            body: JSON.stringify({ emailOrUsername, password })
        });
        appState.setTokens(resp.accessToken, resp.refreshToken);
        await this.loadCurrentUser();
        return resp;
    }

    async register(name, email, password, phone = null, countryCode = null) {
        return await this.request('/api/v1/auth/register', {
            method: 'POST',
            body: JSON.stringify({ name, email, password, phone, countryCode })
        });
    }

    async verifyEmail(token) {
        return await this.request('/api/v1/auth/verify-email', {
            method: 'POST',
            body: JSON.stringify({ token })
        });
    }

    async refreshToken(token) {
        const response = await fetch(this.baseUrl + '/api/v1/auth/refresh', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ refreshToken: token })
        });
        let data;
        try {
            data = await response.json();
        } catch {
            data = null;
        }
        if (!response.ok) {
            throw data || { code: 'TOKEN_REFRESH_FAILED', message: 'Could not refresh the session' };
        }
        return data;
    }

    async logout() {
        try {
            if (appState.refreshToken) {
                await this.request('/api/v1/auth/logout', {
                    method: 'POST',
                    body: JSON.stringify({ refreshToken: appState.refreshToken })
                });
            }
        } finally {
            appState.clearAuth();
        }
    }

    async loadCurrentUser() {
        const user = await this.request('/api/v1/users/me');
        appState.setCurrentUser(user);
        return user;
    }

    // -------------------------------------------------------------------------
    // Meeting Endpoints
    // -------------------------------------------------------------------------

    async createInstantMeeting(meetingName = 'Instant Meeting') {
        return await this.request('/api/v1/meetings/instant', {
            method: 'POST',
            body: JSON.stringify({
                meetingName
            })
        });
    }

    async scheduleMeeting(payload) {
        return await this.request('/api/v1/meetings', {
            method: 'POST',
            body: JSON.stringify(payload)
        });
    }

    async getMeeting(meetingId) {
        return await this.request(`/api/v1/meetings/${meetingId}`);
    }

    async getMeetingDefaults() {
        return await this.request('/api/v1/meeting-defaults');
    }

    async getMeetingConfiguration(meetingId) {
        return await this.request(`/api/v1/meetings/${meetingId}/configuration`);
    }

    async startMeeting(meetingId) {
        return await this.request(`/api/v1/meetings/${meetingId}/start`, { method: 'POST' });
    }

    async endMeeting(meetingId) {
        return await this.request(`/api/v1/meetings/${meetingId}/end`, { method: 'POST' });
    }

    async getMeetingHistory(page = 0, size = 20) {
        return await this.request(`/api/v1/meetings/history?page=${page}&size=${size}`);
    }

    // -------------------------------------------------------------------------
    // Participant Endpoints
    // -------------------------------------------------------------------------

    async joinMeeting(meetingId, deviceType = 'WEB') {
        return await this.request(`/api/v1/meetings/${meetingId}/join`, {
            method: 'POST',
            body: JSON.stringify({ deviceType })
        });
    }

    async leaveMeeting(meetingId) {
        return await this.request(`/api/v1/meetings/${meetingId}/leave`, { method: 'POST' });
    }

    async listParticipants(meetingId, page = 0, size = 50) {
        return await this.request(`/api/v1/meetings/${meetingId}/participants?page=${page}&size=${size}`);
    }

    async admitParticipant(meetingId, participantId) {
        return await this.request(`/api/v1/meetings/${meetingId}/admit`, {
            method: 'POST',
            body: JSON.stringify({ participantId })
        });
    }

    async denyParticipant(meetingId, participantId) {
        return await this.request(`/api/v1/meetings/${meetingId}/deny`, {
            method: 'POST',
            body: JSON.stringify({ participantId })
        });
    }

    // -------------------------------------------------------------------------
    // Recording Endpoints
    // -------------------------------------------------------------------------

    async startRecording(meetingId) {
        return await this.request(`/api/v1/meetings/${meetingId}/recordings/start`, { method: 'POST' });
    }

    async stopRecording(meetingId, recordingId, file) {
        const body = new FormData();
        body.append('file', file, `recording-${recordingId}.webm`);
        return await this.request(`/api/v1/meetings/${meetingId}/recordings/${recordingId}/stop`, {
            method: 'POST',
            body
        });
    }

    async listRecordings(meetingId) {
        return await this.request(`/api/v1/meetings/${meetingId}/recordings`);
    }

    async getRecordingDownloadUrl(recordingId) {
        return await this.request(`/api/v1/recordings/${recordingId}/download`);
    }

    // -------------------------------------------------------------------------
    // Media Attachments & Quota
    // -------------------------------------------------------------------------

    // -------------------------------------------------------------------------
    // Admin Endpoints
    // -------------------------------------------------------------------------

    async searchUsers(query, page = 0, size = 20) {
        return await this.request(`/api/v1/admin/users?query=${encodeURIComponent(query)}&page=${page}&size=${size}`);
    }

    async blockUser(userId, reason = 'Administrative block', blockType = 'PERMANENT') {
        return await this.request(`/api/v1/admin/users/${userId}/block`, {
            method: 'PUT',
            body: JSON.stringify({ reason, blockType })
        });
    }

    async unblockUser(userId) {
        return await this.request(`/api/v1/admin/users/${userId}/unblock`, { method: 'PUT' });
    }

    async updateUserRole(userId, role) {
        return await this.request(`/api/v1/admin/users/${userId}/role`, {
            method: 'PUT',
            body: JSON.stringify({ role })
        });
    }

    async getAuditRecords(entityType = '', action = '', page = 0, size = 20) {
        const params = new URLSearchParams({ page: String(page), size: String(size) });
        if (entityType) params.set('entityType', entityType);
        if (action) params.set('action', action);
        return await this.request(`/api/v1/admin/audit?${params.toString()}`);
    }

    async getConfigurations() {
        return await this.request('/api/v1/admin/configurations');
    }

    async updateConfigurations(configs) {
        return await this.request('/api/v1/admin/configurations', {
            method: 'PUT',
            body: JSON.stringify({ configurations: configs })
        });
    }
}

export const apiClient = new ApiClient();
