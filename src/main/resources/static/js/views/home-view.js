import { apiClient } from '../services/api-client.js';
import { appState } from '../state/app-state.js';
import { eventBus } from '../state/event-bus.js';

/**
 * Home and meetings pages for starting, joining, scheduling, and reviewing meetings.
 */
export class HomeView {
    constructor(container, page = 'home') {
        this.container = container;
        this.page = page;
        this.history = [];
        this.historyScrollbarTimeout = null;
        this.historyResizeObserver = null;
    }

    async mount() {
        if (!appState.currentUser && appState.token) {
            try {
                await apiClient.loadCurrentUser();
            } catch {
                window.location.hash = '#/login';
                return;
            }
        }

        this.render();
        this.bindEvents();
        if (this.page === 'meetings') {
            await this.loadHistory();
        }
    }

    render() {
        const user = appState.currentUser || {};
        const isAdmin = user.roles && (user.roles.includes('ADMIN') || user.roles.includes('SUPER_ADMIN'));

        const isMeetingsPage = this.page === 'meetings';

        this.container.innerHTML = `
            <header class="navbar">
                <a class="navbar-brand" href="#/home">
                    <span class="logo-icon"><img src="img/leaf-logo.svg" alt=""></span>
                    <span>Leaf Meeting</span>
                </a>
                <div class="navbar-menu">
                    <nav class="primary-nav" aria-label="Main navigation">
                        <a href="#/home" class="nav-link ${isMeetingsPage ? '' : 'active'}" ${isMeetingsPage ? '' : 'aria-current="page"'}>Home</a>
                        <a href="#/meetings" class="nav-link ${isMeetingsPage ? 'active' : ''}" ${isMeetingsPage ? 'aria-current="page"' : ''}>Meetings</a>
                        ${isAdmin ? '<a href="#/admin" class="nav-link">Admin</a>' : ''}
                    </nav>
                    <details class="profile-menu">
                        <summary class="profile-card">
                            <span class="avatar">${(user.name || 'U').substring(0, 2).toUpperCase()}</span>
                            <span class="profile-card-text">
                                <span class="profile-name">${user.name || 'User'}</span>
                                <span class="profile-username">@${user.username || ''}</span>
                            </span>
                        </summary>
                        <div class="profile-dropdown">
                            <button id="btn-logout" class="profile-logout-button" type="button">Log out</button>
                        </div>
                    </details>
                </div>
            </header>

            <main class="page-content home-page ${isMeetingsPage ? '' : 'home-landing'}">
                ${isMeetingsPage ? `
                    <div class="page-heading meetings-heading">
                        <div>
                            <h1>Meetings</h1>
                            <p>Schedule upcoming meetings and review past sessions and recordings.</p>
                        </div>
                        <button id="btn-open-schedule" class="btn btn-primary">＋ Schedule Meeting</button>
                    </div>
                    <section class="card meetings-history-card">
                        <div class="card-header history-card-header">
                            <div>
                                <h2 class="card-title">Meeting History &amp; Recordings</h2>
                                <p class="card-subtitle">Review past sessions, attendance records, and downloadable media.</p>
                            </div>
                            <button id="btn-refresh-history" class="btn btn-secondary btn-sm">🔄 Refresh</button>
                        </div>
                        <div class="history-scroll-area">
                            <div id="history-day-list" class="history-day-list" aria-live="polite">
                                <div class="history-loading">Loading history...</div>
                            </div>
                            <div class="history-scrollbar" aria-hidden="true">
                                <div class="history-scrollbar-thumb"></div>
                            </div>
                        </div>
                    </section>
                    <div id="schedule-modal-container"></div>
                ` : `
                    <section class="home-welcome">
                        <h1>Welcome back, ${user.name || 'Guest'}</h1>
                        <p>Start a new meeting or join one with a code.</p>
                    </section>
                    <div class="home-actions">
                        <section class="card action-card action-card-start">
                            <div class="card-header">
                                <span class="action-card-icon" aria-hidden="true">⚡</span>
                                <h2 class="card-title">Start a meeting</h2>
                                <p class="card-subtitle">Create an instant meeting and invite others to join.</p>
                            </div>
                            <button id="btn-instant-meet" class="btn btn-primary" style="width: 100%;">Start Instant Meeting</button>
                        </section>
                        <section class="card action-card action-card-join">
                            <div class="card-header">
                                <span class="action-card-icon" aria-hidden="true">🔗</span>
                                <h2 class="card-title">Join a meeting</h2>
                                <p class="card-subtitle">Enter a meeting code or invitation link to join.</p>
                            </div>
                            <form id="join-meeting-form" class="join-code-form">
                                <input type="text" id="input-join-code" class="form-control" placeholder="Meeting code or link" aria-label="Meeting code or invitation link" required>
                                <button id="btn-join-code" type="submit" class="btn btn-success">Join Meeting</button>
                            </form>
                        </section>
                    </div>
                `}
            </main>
        `;
    }

    bindEvents() {
        const btnLogout = this.container.querySelector('#btn-logout');
        if (btnLogout) {
            btnLogout.onclick = async () => {
                await apiClient.logout();
                window.location.hash = '#/login';
            };
        }

        const btnInstant = this.container.querySelector('#btn-instant-meet');
        if (btnInstant) {
            btnInstant.onclick = async () => {
                try {
                    btnInstant.disabled = true;
                    btnInstant.textContent = 'Connecting...';
                    const resp = await apiClient.createInstantMeeting();
                    appState.setMeeting(resp.meeting, resp.meetingSessionId, resp.sfuSession);
                    eventBus.emit('TOAST_MESSAGE', { type: 'success', text: 'Instant meeting provisioned!' });
                    window.location.hash = `#/meet/${resp.meeting.id}`;
                } catch (err) {
                    btnInstant.disabled = false;
                    btnInstant.textContent = 'Start Instant Meeting';
                    eventBus.emit('TOAST_MESSAGE', { type: 'error', text: err.message || 'Could not create meeting.' });
                }
            };
        }

        const joinForm = this.container.querySelector('#join-meeting-form');
        const btnJoin = this.container.querySelector('#btn-join-code');
        const inputJoin = this.container.querySelector('#input-join-code');
        if (joinForm && btnJoin && inputJoin) {
            joinForm.onsubmit = async (event) => {
                event.preventDefault();
                let code = inputJoin.value.trim();
                if (!code) return;

                // Support pasting full meeting URLs e.g. http://.../#/meet/XYZ/lobby
                const urlMatch = code.match(/#\/meet\/([^/]+)/);
                if (urlMatch) {
                    code = urlMatch[1];
                }

                btnJoin.disabled = true;
                btnJoin.textContent = 'Verifying...';

                try {
                    const meeting = await apiClient.getMeeting(code);
                    window.location.hash = `#/meet/${meeting.id}/lobby`;
                } catch (err) {
                    btnJoin.disabled = false;
                    btnJoin.textContent = 'Join';
                    eventBus.emit('TOAST_MESSAGE', {
                        type: 'error',
                        text: err.message || `Meeting "${code}" was not found.`
                    });
                }
            };
        }

        const btnOpenSchedule = this.container.querySelector('#btn-open-schedule');
        if (btnOpenSchedule) {
            btnOpenSchedule.onclick = () => this.showScheduleModal();
        }

        const btnRefresh = this.container.querySelector('#btn-refresh-history');
        if (btnRefresh) {
            btnRefresh.onclick = () => this.loadHistory();
        }

        this.bindHistoryScrollbar();
    }

    bindHistoryScrollbar() {
        const historyList = this.container.querySelector('#history-day-list');
        const track = this.container.querySelector('.history-scrollbar');
        const thumb = this.container.querySelector('.history-scrollbar-thumb');
        if (!historyList || !track || !thumb) return;

        const updateThumb = () => {
            const scrollable = historyList.scrollHeight > historyList.clientHeight + 1;
            track.hidden = !scrollable;
            if (!scrollable) return;

            const trackHeight = track.clientHeight;
            const thumbHeight = Math.min(
                trackHeight,
                Math.max(28, trackHeight * historyList.clientHeight / historyList.scrollHeight)
            );
            const maxThumbTop = trackHeight - thumbHeight;
            const scrollProgress = historyList.scrollTop / (historyList.scrollHeight - historyList.clientHeight);
            thumb.style.height = `${thumbHeight}px`;
            thumb.style.transform = `translateY(${maxThumbTop * scrollProgress}px)`;
        };
        this.updateHistoryScrollbar = updateThumb;

        const showScrollbar = () => {
            updateThumb();
            track.classList.add('is-visible');
            clearTimeout(this.historyScrollbarTimeout);
            this.historyScrollbarTimeout = setTimeout(() => {
                track.classList.remove('is-visible');
            }, 800);
        };

        historyList.addEventListener('scroll', () => {
            updateThumb();
            showScrollbar();
        }, { passive: true });

        let dragStartY = 0;
        let dragStartScrollTop = 0;
        thumb.addEventListener('pointerdown', event => {
            event.preventDefault();
            dragStartY = event.clientY;
            dragStartScrollTop = historyList.scrollTop;
            thumb.setPointerCapture(event.pointerId);
            showScrollbar();
        });
        thumb.addEventListener('pointermove', event => {
            if (!thumb.hasPointerCapture(event.pointerId)) return;
            const maxScroll = historyList.scrollHeight - historyList.clientHeight;
            const maxThumbTop = track.clientHeight - thumb.offsetHeight;
            if (maxThumbTop <= 0) return;
            historyList.scrollTop = dragStartScrollTop +
                (event.clientY - dragStartY) * maxScroll / maxThumbTop;
        });
        thumb.addEventListener('pointerup', showScrollbar);
        thumb.addEventListener('pointercancel', showScrollbar);
        track.addEventListener('pointerdown', event => {
            if (event.target === thumb) return;
            const bounds = track.getBoundingClientRect();
            const maxThumbTop = track.clientHeight - thumb.offsetHeight;
            if (maxThumbTop <= 0) return;
            const pointerPosition = event.clientY - bounds.top - thumb.offsetHeight / 2;
            const progress = Math.max(0, Math.min(1, pointerPosition / maxThumbTop));
            historyList.scrollTop = progress * (historyList.scrollHeight - historyList.clientHeight);
            showScrollbar();
        });

        this.historyResizeObserver?.disconnect();
        this.historyResizeObserver = new ResizeObserver(updateThumb);
        this.historyResizeObserver.observe(historyList);
        updateThumb();
    }

    async loadHistory() {
        const historyList = this.container.querySelector('#history-day-list');
        if (!historyList) return;

        try {
            const pageResp = await apiClient.getMeetingHistory(0, 100);
            this.history = pageResp.content || [];

            if (this.history.length === 0) {
                historyList.innerHTML = '<div class="history-empty">No meeting records found.</div>';
                this.updateHistoryScrollbar?.();
                return;
            }

            const groups = this.groupHistoryByDay(this.history);
            historyList.innerHTML = groups.map((group, index) => {
                const expanded = this.toLocalDateKey(group.date) === this.toLocalDateKey(new Date());
                return `
                    <section class="history-day">
                        <button class="history-day-header" type="button" aria-expanded="${expanded}"
                                aria-controls="history-meetings-${index}"
                                aria-label="${expanded ? 'Collapse' : 'Expand'} meetings for ${group.label}">
                            <span class="history-day-title-date" role="heading" aria-level="3">${group.label}</span>
                            <span class="history-day-count">${group.meetings.length} meeting${group.meetings.length === 1 ? '' : 's'}</span>
                            <svg class="history-day-chevron" aria-hidden="true" viewBox="0 0 24 24" focusable="false">
                                <path d="m6 9 6 6 6-6" />
                            </svg>
                        </button>
                        <div class="history-meeting-list" id="history-meetings-${index}" ${expanded ? '' : 'inert'}>
                            <div class="history-meeting-list-content">
                                ${group.meetings.map(m => this.renderHistoryMeeting(m)).join('')}
                            </div>
                        </div>
                    </section>
                `;
            }).join('');
            this.historyResizeObserver?.disconnect();
            this.historyResizeObserver?.observe(historyList);
            historyList.querySelectorAll('.history-day').forEach(day => {
                this.historyResizeObserver?.observe(day);
            });
            this.updateHistoryScrollbar?.();

            historyList.querySelectorAll('.history-day-header').forEach(button => {
                button.onclick = () => {
                    this.toggleHistoryDay(button);
                };
            });

            historyList.querySelectorAll('.btn-view-rec').forEach(btn => {
                btn.onclick = () => this.showRecordingsModal(btn.getAttribute('data-id'));
            });

            historyList.querySelectorAll('.btn-copy-meeting-code').forEach(btn => {
                btn.onclick = async () => {
                    const code = btn.closest('.history-meeting-meta').querySelector('code').textContent;
                    try {
                        await navigator.clipboard.writeText(code);
                        eventBus.emit('TOAST_MESSAGE', { type: 'success', text: 'Meeting code copied to clipboard.' });
                    } catch {
                        eventBus.emit('TOAST_MESSAGE', { type: 'error', text: 'Could not copy the meeting code to clipboard.' });
                    }
                };
            });
        } catch (err) {
            historyList.innerHTML = '<div class="history-empty history-error">Failed to load history.</div>';
            this.updateHistoryScrollbar?.();
        }

    }

    toggleHistoryDay(button) {
        const day = button.closest('.history-day');
        const meetingList = day.querySelector('.history-meeting-list');
        const expanded = button.getAttribute('aria-expanded') === 'true';
        const nextExpanded = !expanded;

        meetingList.inert = !nextExpanded;
        button.setAttribute('aria-expanded', String(nextExpanded));
        button.setAttribute('aria-label',
            `${nextExpanded ? 'Collapse' : 'Expand'} meetings for ${day.querySelector('.history-day-title-date').textContent}`);
        requestAnimationFrame(() => this.updateHistoryScrollbar?.());
    }

    groupHistoryByDay(meetings) {
        const groups = new Map();

        for (const meeting of meetings) {
            const dateValue = meeting.actualStart || meeting.scheduledStart || meeting.createdAt;
            const date = dateValue ? new Date(dateValue) : new Date();
            const key = this.toLocalDateKey(date);
            if (!groups.has(key)) {
                groups.set(key, { date, meetings: [] });
            }
            groups.get(key).meetings.push(meeting);
        }

        return Array.from(groups.values())
            .sort((a, b) => b.date.getTime() - a.date.getTime())
            .map(group => ({
                ...group,
                label: this.formatHistoryDay(group.date)
            }));
    }

    toLocalDateKey(date) {
        const year = date.getFullYear();
        const month = String(date.getMonth() + 1).padStart(2, '0');
        const day = String(date.getDate()).padStart(2, '0');
        return `${year}-${month}-${day}`;
    }

    formatHistoryDay(date) {
        const today = new Date();
        const yesterday = new Date();
        yesterday.setDate(today.getDate() - 1);

        if (this.toLocalDateKey(date) === this.toLocalDateKey(today)) return 'Today';
        if (this.toLocalDateKey(date) === this.toLocalDateKey(yesterday)) return 'Yesterday';
        return date.toLocaleDateString(undefined, {
            weekday: 'long',
            year: 'numeric',
            month: 'long',
            day: 'numeric'
        });
    }

    renderHistoryMeeting(meeting) {
        const dateValue = meeting.actualStart || meeting.scheduledStart || meeting.createdAt;
        const time = dateValue
            ? new Date(dateValue).toLocaleTimeString(undefined, { hour: '2-digit', minute: '2-digit' })
            : 'Time not set';
        const statusClass = meeting.status === 'LIVE' ? 'badge-live' : 'badge-ready';
        const meetingCode = meeting.meetingCode || meeting.id;

        return `
            <article class="history-meeting">
                <time class="history-meeting-time">${time}</time>
                <div class="history-meeting-main">
                    <div class="history-meeting-name">${meeting.meetingName || 'Meeting'}</div>
                    <div class="history-meeting-meta">
                        <code>${meetingCode}</code>
                        <button class="btn-copy-meeting-code" type="button" aria-label="Copy meeting code"
                                title="Copy meeting code">
                            <svg aria-hidden="true" viewBox="0 0 24 24" focusable="false">
                                <path d="M8 8V5a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-3M5 8h9a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2Z" />
                            </svg>
                        </button>
                    </div>
                </div>
                <span class="badge ${statusClass}">${meeting.status}</span>
                <div class="history-meeting-actions">
                    ${meeting.status === 'COMPLETED' ? '' : `<a href="#/meet/${meeting.id}/lobby" class="btn btn-secondary btn-sm">Join</a>`}
                    <button class="btn btn-secondary btn-sm btn-view-rec" data-id="${meeting.id}">Recordings</button>
                </div>
            </article>
        `;
    }

    showScheduleModal() {
        const modalContainer = this.container.querySelector('#schedule-modal-container');
        modalContainer.innerHTML = `
            <div class="modal-backdrop">
                <div class="modal">
                    <div class="modal-header">
                        <h3 class="modal-title">Schedule New Meeting</h3>
                        <button class="btn btn-secondary btn-sm close-modal">✕</button>
                    </div>
                    <form id="form-schedule">
                        <div class="modal-body">
                            <div class="form-group">
                                <label class="form-label">Meeting Title</label>
                                <input type="text" id="sched-title" class="form-control" required placeholder="Weekly Team Sync">
                            </div>
                            <div class="form-group">
                                <label class="form-label">Description (Optional)</label>
                                <textarea id="sched-desc" class="form-control" rows="2" placeholder="Topics and agenda..."></textarea>
                            </div>
                            <div class="schedule-time-grid">
                                ${['start', 'end'].map((type, index) => `
                                    <div class="form-group schedule-date-time" data-schedule-type="${type}">
                                        <label class="form-label" for="sched-${type}-trigger">${index === 0 ? 'Start date and time' : 'End date and time'}</label>
                                        <button type="button" id="sched-${type}-trigger" class="form-control schedule-date-time-trigger" aria-expanded="false">
                                            Choose date and time
                                        </button>
                                        <div class="schedule-picker" hidden>
                                            <div class="schedule-calendar-header">
                                                <button type="button" class="schedule-calendar-nav" data-calendar-action="previous" aria-label="Previous month">‹</button>
                                                <strong class="schedule-calendar-month"></strong>
                                                <button type="button" class="schedule-calendar-nav" data-calendar-action="next" aria-label="Next month">›</button>
                                            </div>
                                            <div class="schedule-calendar-weekdays" aria-hidden="true">
                                                <span>Su</span><span>Mo</span><span>Tu</span><span>We</span><span>Th</span><span>Fr</span><span>Sa</span>
                                            </div>
                                            <div class="schedule-calendar-days"></div>
                                            <div class="schedule-picker-time">
                                                <span class="form-label">Choose time</span>
                                                <div class="schedule-clock" role="group" aria-label="${index === 0 ? 'Start' : 'End'} time">
                                                    <div class="schedule-clock-face" aria-hidden="true">
                                                        <span class="schedule-clock-hand schedule-clock-hour"></span>
                                                        <span class="schedule-clock-hand schedule-clock-minute"></span>
                                                        <span class="schedule-clock-center"></span>
                                                    </div>
                                                    <div class="schedule-clock-inputs">
                                                        <label class="visually-hidden" for="sched-${type}-hour">Hour</label>
                                                        <select id="sched-${type}-hour" class="form-control schedule-clock-hour-select" aria-label="Hour">
                                                            ${Array.from({ length: 24 }, (_, hour) => `<option value="${String(hour).padStart(2, '0')}">${String(hour).padStart(2, '0')}</option>`).join('')}
                                                        </select>
                                                        <span aria-hidden="true">:</span>
                                                        <label class="visually-hidden" for="sched-${type}-minute">Minute</label>
                                                        <select id="sched-${type}-minute" class="form-control schedule-clock-minute-select" aria-label="Minute">
                                                            ${Array.from({ length: 60 }, (_, minute) => `<option value="${String(minute).padStart(2, '0')}">${String(minute).padStart(2, '0')}</option>`).join('')}
                                                        </select>
                                                    </div>
                                                </div>
                                            </div>
                                            <button type="button" class="btn btn-primary btn-sm schedule-picker-apply" disabled>Set date and time</button>
                                        </div>
                                    </div>
                                `).join('')}
                            </div>
                            <h4>Meeting options</h4>
                            <div class="meeting-options-list">
                                <div class="form-check meeting-option">
                                    <input type="checkbox" id="sched-rec" checked>
                                    <label for="sched-rec">Allow recording</label>
                                </div>
                                <div class="form-check meeting-option">
                                    <input type="checkbox" id="sched-screen-sharing" checked>
                                    <label for="sched-screen-sharing">Allow screen sharing</label>
                                </div>
                                <div class="form-check meeting-option">
                                    <input type="checkbox" id="sched-chat" checked>
                                    <label for="sched-chat">Allow meeting chat</label>
                                </div>
                                <div class="form-check meeting-option">
                                    <input type="checkbox" id="sched-participant-auto-join" checked>
                                    <label for="sched-participant-auto-join">Allow participants to join automatically</label>
                                </div>
                            </div>
                        </div>
                        <div class="modal-footer">
                            <button type="button" class="btn btn-secondary close-modal">Cancel</button>
                            <button type="submit" class="btn btn-primary">Schedule</button>
                        </div>
                    </form>
                </div>
            </div>
        `;

        const closeModal = () => modalContainer.innerHTML = '';
        modalContainer.querySelectorAll('.close-modal').forEach(b => b.onclick = closeModal);
        const scheduleValues = { start: null, end: null };
        const pickerDrafts = {
            start: { date: null, hour: '09', minute: '00', month: new Date() },
            end: { date: null, hour: '09', minute: '00', month: new Date() }
        };
        const localDateKey = (date) => this.toLocalDateKey(date);
        const renderPicker = (picker) => {
            const type = picker.dataset.scheduleType;
            const draft = pickerDrafts[type];
            const year = draft.month.getFullYear();
            const month = draft.month.getMonth();
            const firstWeekday = new Date(year, month, 1).getDay();
            const daysInMonth = new Date(year, month + 1, 0).getDate();
            picker.querySelector('.schedule-calendar-month').textContent =
                draft.month.toLocaleDateString(undefined, { month: 'long', year: 'numeric' });

            const cells = Array.from({ length: firstWeekday }, () => '<span class="schedule-calendar-empty"></span>');
            for (let day = 1; day <= daysInMonth; day += 1) {
                const date = new Date(year, month, day);
                const dateKey = localDateKey(date);
                const isSelected = draft.date === dateKey;
                const isToday = localDateKey(new Date()) === dateKey;
                cells.push(`
                    <button type="button" class="schedule-calendar-day${isSelected ? ' is-selected' : ''}${isToday ? ' is-today' : ''}"
                            data-calendar-day="${day}" aria-pressed="${isSelected}" aria-label="${date.toLocaleDateString()}">${day}</button>
                `);
            }
            picker.querySelector('.schedule-calendar-days').innerHTML = cells.join('');
            const hourAngle = (Number(draft.hour) % 12) * 30 + Number(draft.minute) * 0.5;
            const minuteAngle = Number(draft.minute) * 6;
            picker.querySelector('.schedule-clock-hour').style.transform = `translateX(-50%) rotate(${hourAngle}deg)`;
            picker.querySelector('.schedule-clock-minute').style.transform = `translateX(-50%) rotate(${minuteAngle}deg)`;
            picker.querySelector('.schedule-picker-apply').disabled = !draft.date;
        };

        modalContainer.querySelectorAll('.schedule-date-time').forEach(picker => {
            const type = picker.dataset.scheduleType;
            const draft = pickerDrafts[type];
            const trigger = picker.querySelector('.schedule-date-time-trigger');
            const hourSelect = picker.querySelector(`#sched-${type}-hour`);
            const minuteSelect = picker.querySelector(`#sched-${type}-minute`);
            hourSelect.value = draft.hour;
            minuteSelect.value = draft.minute;
            renderPicker(picker);

            trigger.onclick = () => {
                const shouldOpen = picker.querySelector('.schedule-picker').hidden;
                modalContainer.querySelectorAll('.schedule-picker').forEach(panel => {
                    panel.hidden = true;
                    panel.parentElement.querySelector('.schedule-date-time-trigger').setAttribute('aria-expanded', 'false');
                });
                picker.querySelector('.schedule-picker').hidden = !shouldOpen;
                trigger.setAttribute('aria-expanded', String(shouldOpen));
            };
            const updateClock = () => {
                draft.hour = hourSelect.value;
                draft.minute = minuteSelect.value;
                renderPicker(picker);
            };
            hourSelect.onchange = updateClock;
            minuteSelect.onchange = updateClock;
            picker.onclick = (event) => {
                const button = event.target.closest('button');
                if (!button) return;
                const action = button.dataset.calendarAction;
                if (action) {
                    draft.month.setDate(1);
                    draft.month.setMonth(draft.month.getMonth() + (action === 'next' ? 1 : -1));
                    renderPicker(picker);
                    return;
                }
                if (button.dataset.calendarDay) {
                    const selectedDate = new Date(draft.month.getFullYear(), draft.month.getMonth(), Number(button.dataset.calendarDay));
                    draft.date = localDateKey(selectedDate);
                    renderPicker(picker);
                    return;
                }
                if (button.classList.contains('schedule-picker-apply') && draft.date) {
                    const time = `${draft.hour}:${draft.minute}`;
                    scheduleValues[type] = `${draft.date}T${time}`;
                    const value = new Date(scheduleValues[type]);
                    trigger.textContent = value.toLocaleString(undefined, {
                        year: 'numeric',
                        month: 'short',
                        day: 'numeric',
                        hour: 'numeric',
                        minute: '2-digit'
                    });
                    picker.querySelector('.schedule-picker').hidden = true;
                    trigger.setAttribute('aria-expanded', 'false');
                }
            };
        });
        apiClient.getMeetingDefaults().then(defaults => {
            modalContainer.querySelector('#sched-rec').checked = defaults.recordingEnabled;
            modalContainer.querySelector('#sched-screen-sharing').checked = defaults.allowScreenSharing;
            modalContainer.querySelector('#sched-chat').checked = defaults.allowChat;
            modalContainer.querySelector('#sched-participant-auto-join').checked = defaults.allowParticipantAutoJoin;
        }).catch(error => {
            eventBus.emit('TOAST_MESSAGE', {
                type: 'error',
                text: error.message || 'Could not load default meeting options.'
            });
        });

        modalContainer.querySelector('#form-schedule').onsubmit = async (e) => {
            e.preventDefault();
            const meetingName = modalContainer.querySelector('#sched-title').value.trim();
            const description = modalContainer.querySelector('#sched-desc').value.trim();
            try {
                await apiClient.scheduleMeeting({
                    meetingName,
                    description,
                    scheduledStart: scheduleValues.start ? new Date(scheduleValues.start).toISOString() : null,
                    scheduledEnd: scheduleValues.end ? new Date(scheduleValues.end).toISOString() : null,
                    recordingEnabled: modalContainer.querySelector('#sched-rec').checked,
                    allowScreenSharing: modalContainer.querySelector('#sched-screen-sharing').checked,
                    allowChat: modalContainer.querySelector('#sched-chat').checked,
                    allowParticipantAutoJoin: modalContainer.querySelector('#sched-participant-auto-join').checked
                });
                eventBus.emit('TOAST_MESSAGE', { type: 'success', text: 'Meeting scheduled successfully!' });
                closeModal();
                this.loadHistory();
            } catch (err) {
                eventBus.emit('TOAST_MESSAGE', { type: 'error', text: err.message || 'Scheduling failed.' });
            }
        };
    }

    async showRecordingsModal(meetingId) {
        const modalContainer = this.container.querySelector('#schedule-modal-container');
        modalContainer.innerHTML = `
            <div class="modal-backdrop">
                <div class="modal">
                    <div class="modal-header">
                        <h3 class="modal-title">Meeting Recordings</h3>
                        <button class="btn btn-secondary btn-sm close-modal">✕</button>
                    </div>
                    <div class="modal-body" id="recordings-list-body">
                        <p style="text-align: center; color: var(--text-muted);">Fetching recordings from storage...</p>
                    </div>
                    <div class="modal-footer">
                        <button type="button" class="btn btn-secondary close-modal">Close</button>
                    </div>
                </div>
            </div>
        `;

        const closeModal = () => modalContainer.innerHTML = '';
        modalContainer.querySelectorAll('.close-modal').forEach(b => b.onclick = closeModal);

        try {
            const list = await apiClient.listRecordings(meetingId);
            const body = modalContainer.querySelector('#recordings-list-body');

            if (!list || list.length === 0) {
                body.innerHTML = '<p style="text-align: center; color: var(--text-muted);">No recordings available for this meeting.</p>';
                return;
            }

            body.innerHTML = list.map(r => `
                <div class="card" style="margin-bottom: 0.75rem; padding: 0.75rem; display: flex; justify-content: space-between; align-items: center;">
                    <div>
                        <div style="font-weight: 600; font-size: 0.85rem;">Status: <span class="badge ${r.recordingStatus === 'READY' ? 'badge-ready' : 'badge-pending'}">${r.recordingStatus}</span></div>
                        <div style="font-size: 0.75rem; color: var(--text-muted);">Duration: ${r.durationSeconds}s | Size: ${(r.fileSize / 1024 / 1024).toFixed(2)} MB</div>
                    </div>
                    ${r.recordingStatus === 'READY' ? `
                        <button class="btn btn-primary btn-sm btn-download-rec" data-recid="${r.id}">Download</button>
                    ` : ''}
                </div>
            `).join('');

            body.querySelectorAll('.btn-download-rec').forEach(btn => {
                btn.onclick = async () => {
                    const recId = btn.getAttribute('data-recid');
                    try {
                        const dl = await apiClient.getRecordingDownloadUrl(recId);
                        window.open(dl.downloadUrl, '_blank');
                    } catch (err) {
                        eventBus.emit('TOAST_MESSAGE', { type: 'error', text: 'Could not generate download link.' });
                    }
                };
            });
        } catch {
            modalContainer.querySelector('#recordings-list-body').innerHTML = '<p style="color: var(--danger);">Failed to retrieve recordings.</p>';
        }
    }

    destroy() {
        this.container.innerHTML = '';
    }
}
