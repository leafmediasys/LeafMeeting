import { apiClient } from '../services/api-client.js';
import { appState } from '../state/app-state.js';
import { eventBus } from '../state/event-bus.js';

/**
 * Admin Portal View Controller for user moderation, cluster policy configuration,
 * and centralized audit log exploration.
 */
export class AdminView {
    constructor(container) {
        this.container = container;
        this.currentTab = 'users';
    }

    async mount() {
        if (!appState.currentUser) {
            try {
                await apiClient.loadCurrentUser();
            } catch {
                window.location.hash = '#/login';
                return;
            }
        }

        const roles = (appState.currentUser && appState.currentUser.roles) || [];
        if (!roles.includes('ADMIN') && !roles.includes('SUPER_ADMIN')) {
            eventBus.emit('TOAST_MESSAGE', { type: 'error', text: 'Access Denied: Administrator role required.' });
            window.location.hash = '#/home';
            return;
        }

        this.render();
        this.bindEvents();
        await this.loadTabContent();
    }

    render() {
        this.container.innerHTML = `
            <header class="navbar">
                <div class="navbar-brand">
                    <span class="logo-icon"><img src="img/leaf-logo.svg" alt=""></span>
                    <span>Leaf Meeting Administration</span>
                </div>
                <div class="navbar-menu admin-navbar-menu">
                    <a href="#/home" class="btn btn-secondary btn-sm">⬅️ Back to App</a>
                    <div class="admin-navbar-user">
                        <div class="avatar" style="background: linear-gradient(135deg, var(--danger), var(--warning));">AD</div>
                        <span class="admin-navbar-user-name">${appState.currentUser.name}</span>
                    </div>
                </div>
            </header>

            <main class="page-content" style="flex: 1; overflow-y: auto; max-width: 1200px; margin: 0 auto; width: 100%;">
                <div class="page-heading" style="margin-bottom: 2rem;">
                    <h1>System Configuration and Administration</h1>
                    <p>Manage user accounts, enforce meeting limits, and inspect audit trails.</p>
                </div>

                <div class="tabs">
                    <button class="tab-btn ${this.currentTab === 'users' ? 'active' : ''}" data-tab="users">User Governance</button>
                    <button class="tab-btn ${this.currentTab === 'config' ? 'active' : ''}" data-tab="config">Application Configurations</button>
                    <button class="tab-btn ${this.currentTab === 'audit' ? 'active' : ''}" data-tab="audit">Audit Log Trail</button>
                </div>

                <div id="admin-tab-content">
                    <p style="text-align: center; color: var(--text-muted);">Loading view...</p>
                </div>
            </main>
        `;
    }

    bindEvents() {
        this.container.querySelectorAll('.tab-btn').forEach(btn => {
            btn.onclick = () => {
                this.currentTab = btn.getAttribute('data-tab');
                this.container.querySelectorAll('.tab-btn').forEach(b => b.classList.remove('active'));
                btn.classList.add('active');
                this.loadTabContent();
            };
        });
    }

    async loadTabContent() {
        const contentEl = this.container.querySelector('#admin-tab-content');
        if (!contentEl) return;

        if (this.currentTab === 'users') {
            await this.renderUsersTab(contentEl);
        } else if (this.currentTab === 'config') {
            await this.renderConfigTab(contentEl);
        } else if (this.currentTab === 'audit') {
            await this.renderAuditTab(contentEl);
        }
    }

    async renderUsersTab(container) {
        container.innerHTML = `
            <div class="card" style="margin-bottom: 1.5rem;">
                <div class="admin-search-form" style="display: flex; gap: 0.75rem;">
                    <input type="text" id="admin-user-search-input" class="form-control" placeholder="Search by name, email, or username...">
                    <button id="btn-admin-search-users" class="btn btn-primary">Search</button>
                </div>
            </div>

            <div class="card">
                <div class="table-container">
                    <table class="data-table">
                        <thead>
                            <tr>
                                <th>Name / Username</th>
                                <th>Email</th>
                                <th>Status</th>
                                <th>Roles</th>
                                <th>Actions</th>
                            </tr>
                        </thead>
                        <tbody id="admin-users-tbody">
                            <tr><td colspan="5" style="text-align: center; color: var(--text-muted);">Search users above to inspect accounts.</td></tr>
                        </tbody>
                    </table>
                </div>
            </div>
        `;

        const input = container.querySelector('#admin-user-search-input');
        const searchBtn = container.querySelector('#btn-admin-search-users');
        const tbody = container.querySelector('#admin-users-tbody');
        const canManageRoles = (appState.currentUser?.roles || []).includes('SUPER_ADMIN');

        const doSearch = async () => {
            const query = input.value.trim();
            if (!query) return;

            tbody.innerHTML = '<tr><td colspan="5" style="text-align: center;">Searching...</td></tr>';
            try {
                const pageResp = await apiClient.searchUsers(query);
                const users = pageResp.content || [];

                if (users.length === 0) {
                    tbody.innerHTML = '<tr><td colspan="5" style="text-align: center; color: var(--text-muted);">No users found.</td></tr>';
                    return;
                }

                const renderRoleCell = (user, editing = false) => {
                    const roles = user.roles || [];
                    const selectedRole = ['SUPER_ADMIN', 'ADMIN', 'USER']
                        .find(role => roles.includes(role)) || 'USER';
                    if (editing) {
                        return `
                            <select class="form-control admin-role-select" aria-label="Role for ${this.escapeHtml(user.username || user.name || 'user')}">
                                ${['USER', 'ADMIN', 'SUPER_ADMIN'].map(role => `
                                    <option value="${role}" ${role === selectedRole ? 'selected' : ''}>${role.replace('_', ' ')}</option>
                                `).join('')}
                            </select>
                            <div class="admin-role-actions">
                                <button class="btn btn-primary btn-sm btn-save-role" type="button">Save</button>
                                <button class="btn btn-secondary btn-sm btn-cancel-role" type="button">Cancel</button>
                            </div>
                        `;
                    }
                    return `
                        <div class="admin-user-role-display">
                            <span class="admin-user-roles">${this.escapeHtml(roles.join(', ') || 'USER')}</span>
                            ${canManageRoles ? '<button class="btn-edit-role" type="button" aria-label="Edit role" title="Edit role"><svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="m4 20 4.2-1 11-11a2.1 2.1 0 0 0-3-3l-11 11L4 20Z"/><path d="m13.8 7.2 3 3"/></svg></button>' : ''}
                        </div>
                    `;
                };

                tbody.innerHTML = users.map(u => `
                    <tr data-user-id="${u.id}">
                        <td>
                            <div style="font-weight: 500;">${this.escapeHtml(u.name || u.username || '—')}</div>
                            <div style="font-size: 0.75rem; color: var(--text-muted);">@${this.escapeHtml(u.username || '')}</div>
                        </td>
                        <td>${this.escapeHtml(u.email || '')}</td>
                        <td><span class="badge ${u.accountStatus === 'ACTIVE' ? 'badge-ready' : 'badge-live'}">${this.escapeHtml(u.accountStatus || 'UNKNOWN')}</span></td>
                        <td class="admin-user-role-cell">${renderRoleCell(u)}</td>
                        <td>
                            ${u.accountStatus === 'BLOCKED' ? `
                                <button class="btn btn-success btn-sm btn-unblock" data-uid="${u.id}">Unblock</button>
                            ` : `
                                <button class="btn btn-danger btn-sm btn-block" data-uid="${u.id}">Block User</button>
                            `}
                        </td>
                    </tr>
                `).join('');

                tbody.querySelectorAll('.btn-edit-role').forEach(button => {
                    button.onclick = () => {
                        const user = users.find(candidate => candidate.id === button.closest('tr').dataset.userId);
                        if (!user) return;
                        const cell = button.closest('.admin-user-role-cell');
                        cell.innerHTML = renderRoleCell(user, true);
                        const select = cell.querySelector('.admin-role-select');
                        cell.querySelector('.btn-cancel-role').onclick = () => {
                            cell.innerHTML = renderRoleCell(user);
                        };
                        cell.querySelector('.btn-save-role').onclick = async (event) => {
                            const saveButton = event.currentTarget;
                            saveButton.disabled = true;
                            try {
                                await apiClient.updateUserRole(user.id, select.value);
                                eventBus.emit('TOAST_MESSAGE', { type: 'success', text: 'User role updated.' });
                                await doSearch();
                            } catch (error) {
                                saveButton.disabled = false;
                                eventBus.emit('TOAST_MESSAGE', {
                                    type: 'error',
                                    text: error.message || error.detail || 'Could not update user role.'
                                });
                            }
                        };
                    };
                });

                tbody.querySelectorAll('.btn-block').forEach(b => {
                    b.onclick = async () => {
                        const uid = b.getAttribute('data-uid');
                        const reason = prompt('Enter reason for blocking this user:', 'Violation of meeting policy');
                        if (reason) {
                            try {
                                await apiClient.blockUser(uid, reason);
                                eventBus.emit('TOAST_MESSAGE', { type: 'success', text: 'User has been blocked.' });
                                await doSearch();
                            } catch (error) {
                                eventBus.emit('TOAST_MESSAGE', {
                                    type: 'error',
                                    text: error.message || error.detail || 'Could not block user.'
                                });
                            }
                        }
                    };
                });

                tbody.querySelectorAll('.btn-unblock').forEach(b => {
                    b.onclick = async () => {
                        const uid = b.getAttribute('data-uid');
                        try {
                            await apiClient.unblockUser(uid);
                            eventBus.emit('TOAST_MESSAGE', { type: 'success', text: 'User has been unblocked.' });
                            await doSearch();
                        } catch (error) {
                            eventBus.emit('TOAST_MESSAGE', {
                                type: 'error',
                                text: error.message || error.detail || 'Could not unblock user.'
                            });
                        }
                    };
                });
            } catch (err) {
                tbody.innerHTML = `<tr><td colspan="5" style="text-align: center; color: var(--danger);">${this.escapeHtml(err.message || 'Search failed.')}</td></tr>`;
            }
        };

        searchBtn.onclick = doSearch;
        input.onkeydown = (e) => { if (e.key === 'Enter') doSearch(); };
    }

    async renderConfigTab(container) {
        container.innerHTML = `
            <div class="card">
                <div class="card-header">
                    <h3 class="card-title">Application Configurations</h3>
                    <p class="card-subtitle">Set defaults for new meetings. Server settings in application.properties are managed separately and require an application restart.</p>
                </div>
                <p id="admin-config-status" role="status" style="margin-bottom: 1rem;"></p>
                <form id="admin-config-form">
                    <section id="admin-meeting-defaults" class="admin-defaults-panel"></section>
                    <div class="admin-defaults-actions">
                        <button type="submit" class="btn btn-primary">Save Defaults</button>
                    </div>
                </form>
            </div>
        `;

        const status = container.querySelector('#admin-config-status');
        const defaultsContainer = container.querySelector('#admin-meeting-defaults');
        const form = container.querySelector('#admin-config-form');
        const saveButton = form.querySelector('button[type="submit"]');
        let configurations;
        try {
            configurations = await apiClient.getConfigurations();
            if (!Array.isArray(configurations)) {
                throw new Error('The configurations endpoint returned an invalid response.');
            }
        } catch (error) {
            status.textContent = error.message || 'Failed to load application configurations.';
            status.style.color = 'var(--danger)';
            return;
        }

        const configValues = new Map(configurations.map(item => [item.configKey, item.configValue]));
        const enabled = (key, fallback = true) => configValues.has(key)
            ? configValues.get(key) === true
            : fallback;
        const number = (key, divisor = 1) => {
            const value = configValues.get(key);
            return typeof value === 'number' && value > 0 ? value / divisor : '';
        };
        defaultsContainer.innerHTML = `
            <div class="admin-defaults-heading">
                <h4>Default meeting options</h4>
                <p>These defaults apply to new meetings. Hosts can change them while scheduling.</p>
            </div>
            <div class="admin-defaults-toggles">
                <label class="admin-default-toggle" for="default-recording">
                    <input type="checkbox" id="default-recording" ${enabled('meeting.defaults.recordingEnabled') ? 'checked' : ''}>
                    <span>Recording</span>
                </label>
                <label class="admin-default-toggle" for="default-screen-sharing">
                    <input type="checkbox" id="default-screen-sharing" ${enabled('meeting.defaults.allowScreenSharing') ? 'checked' : ''}>
                    <span>Screen sharing</span>
                </label>
                <label class="admin-default-toggle" for="default-chat">
                    <input type="checkbox" id="default-chat" ${enabled('meeting.defaults.allowChat') ? 'checked' : ''}>
                    <span>Meeting chat</span>
                </label>
            </div>
            <div class="admin-defaults-grid">
                <div class="form-group">
                    <label class="form-label" for="default-max-duration">Meeting limit (minutes)</label>
                    <input type="number" min="1" id="default-max-duration" class="form-control" value="${number('meeting.defaults.maxDurationMinutes')}" placeholder="No limit">
                </div>
                <div class="form-group">
                    <label class="form-label" for="default-storage-limit">Storage limit (MB)</label>
                    <input type="number" min="1" id="default-storage-limit" class="form-control" value="${number('meeting.defaults.storageLimitBytes', 1048576)}" placeholder="No limit">
                </div>
                <div class="form-group">
                    <label class="form-label" for="default-recording-limit">Recording limit (minutes)</label>
                    <input type="number" min="1" id="default-recording-limit" class="form-control" value="${number('meeting.defaults.recordingLimitMinutes')}" placeholder="No limit">
                </div>
                <div class="form-group">
                    <label class="form-label" for="default-recording-size">Maximum recording size (MB)</label>
                    <input type="number" min="1" id="default-recording-size" class="form-control" value="${number('meeting.defaults.recordingMaxSizeBytes', 1048576)}" placeholder="No limit">
                </div>
                <div class="form-group">
                    <label class="form-label" for="default-retention">Recording retention (days)</label>
                    <input type="number" min="1" id="default-retention" class="form-control" value="${number('meeting.defaults.recordingRetentionDays')}" placeholder="No expiry">
                </div>
            </div>
        `;

        form.onsubmit = async (e) => {
            e.preventDefault();
            const updates = Object.create(null);
            try {
                updates['meeting.defaults.recordingEnabled'] =
                    container.querySelector('#default-recording').checked;
                updates['meeting.defaults.allowScreenSharing'] =
                    container.querySelector('#default-screen-sharing').checked;
                updates['meeting.defaults.allowChat'] =
                    container.querySelector('#default-chat').checked;
                const readPositiveNumber = (id, multiplier = 1) => {
                    const input = container.querySelector(id);
                    if (!input.value.trim()) return null;
                    const value = Number(input.value);
                    if (!Number.isSafeInteger(value) || value <= 0) {
                        throw new Error(`${input.previousElementSibling.textContent} must be a positive whole number.`);
                    }
                    const converted = value * multiplier;
                    if (!Number.isSafeInteger(converted)) {
                        throw new Error(`${input.previousElementSibling.textContent} is too large.`);
                    }
                    return converted;
                };
                updates['meeting.defaults.maxDurationMinutes'] = readPositiveNumber('#default-max-duration');
                updates['meeting.defaults.storageLimitBytes'] = readPositiveNumber('#default-storage-limit', 1048576);
                updates['meeting.defaults.recordingLimitMinutes'] = readPositiveNumber('#default-recording-limit');
                updates['meeting.defaults.recordingMaxSizeBytes'] = readPositiveNumber('#default-recording-size', 1048576);
                updates['meeting.defaults.recordingRetentionDays'] = readPositiveNumber('#default-retention');
            } catch (error) {
                status.textContent = error.message;
                status.style.color = 'var(--danger)';
                return;
            }

            saveButton.disabled = true;
            status.textContent = 'Saving configurations...';
            status.style.color = 'var(--text-muted)';
            try {
                await apiClient.updateConfigurations(updates);
                eventBus.emit('TOAST_MESSAGE', { type: 'success', text: 'Configurations saved.' });
                await this.renderConfigTab(container);
            } catch (error) {
                status.textContent = error.message || 'Failed to save configurations.';
                status.style.color = 'var(--danger)';
                saveButton.disabled = false;
            }
        };
    }

    async renderAuditTab(container) {
        container.innerHTML = `
            <div class="card">
                <div class="card-header" style="display: flex; justify-content: space-between; align-items: center;">
                    <h3 class="card-title">Centralized Audit Log</h3>
                    <button id="btn-refresh-audit" class="btn btn-secondary btn-sm">🔄 Refresh</button>
                </div>
                <div class="table-container">
                    <table class="data-table">
                        <thead>
                            <tr>
                                <th>Timestamp</th>
                                <th>Actor</th>
                                <th>Action</th>
                                <th>Entity</th>
                                <th>Details</th>
                            </tr>
                        </thead>
                        <tbody id="admin-audit-tbody">
                            <tr><td colspan="5" style="text-align: center; color: var(--text-muted);">Fetching audit records...</td></tr>
                        </tbody>
                    </table>
                </div>
            </div>
        `;

        const tbody = container.querySelector('#admin-audit-tbody');
        const loadLogs = async () => {
            try {
                const resp = await apiClient.getAuditRecords('', '', 0, 50);
                const logs = resp.content || [];

                if (logs.length === 0) {
                    tbody.innerHTML = '<tr><td colspan="5" style="text-align: center; color: var(--text-muted);">No audit records found.</td></tr>';
                    return;
                }

                tbody.innerHTML = logs.map(l => {
                    const details = {
                        oldValue: l.oldValue,
                        newValue: l.newValue,
                        metadata: l.metadata
                    };
                    return `
                    <tr>
                        <td style="font-size: 0.8rem;">${this.escapeHtml(l.createdAt ? new Date(l.createdAt).toLocaleString() : '—')}</td>
                        <td><code>${this.escapeHtml(l.performedBy || 'System')}</code></td>
                        <td><span class="badge badge-ready">${this.escapeHtml(l.action || '—')}</span></td>
                        <td>${this.escapeHtml(l.entityType || 'General')} ${l.entityId ? `<code>${this.escapeHtml(l.entityId)}</code>` : ''}</td>
                        <td style="font-size: 0.8rem; color: var(--text-muted);"><code>${this.escapeHtml(JSON.stringify(details))}</code></td>
                    </tr>
                `;
                }).join('');
            } catch (error) {
                tbody.innerHTML = `<tr><td colspan="5" style="text-align: center; color: var(--danger);">${this.escapeHtml(error.message || 'Failed to load audit logs.')}</td></tr>`;
            }
        };

        container.querySelector('#btn-refresh-audit').onclick = loadLogs;
        await loadLogs();
    }

    escapeHtml(value) {
        const element = document.createElement('div');
        element.textContent = String(value ?? '');
        return element.innerHTML.replace(/"/g, '&quot;').replace(/'/g, '&#39;');
    }

    destroy() {
        this.container.innerHTML = '';
    }
}
