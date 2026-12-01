const ICON_PATHS = {
    microphone: '<path d="M12 2a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V5a3 3 0 0 0-3-3Z"/><path d="M19 10v1a7 7 0 0 1-14 0v-1M12 18v4m-4 0h8"/>',
    microphoneOff: '<path d="M9 9v2a3 3 0 0 0 5.12 2.12M15 9V5a3 3 0 0 0-5.83-1M19 10v1a7 7 0 0 1-1.1 3.78M5 10v1a7 7 0 0 0 11.95 4.95M12 18v4m-4 0h8M3 3l18 18"/>',
    camera: '<rect x="3" y="6" width="13" height="12" rx="2"/><path d="m16 10 5-3v10l-5-3z"/>',
    cameraOff: '<path d="M10.5 6H14a2 2 0 0 1 2 2v2l5-3v10l-5-3v2a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h1M3 3l18 18"/>',
    screenShare: '<rect x="3" y="4" width="18" height="13" rx="2"/><path d="M8 21h8m-4-4v4m0-14v6m-3-3 3-3 3 3"/>',
    hand: '<path d="M8 11V5a2 2 0 0 1 4 0v5-7a2 2 0 0 1 4 0v8-6a2 2 0 0 1 4 0v8c0 5-3 8-8 8h-1c-3 0-5-2-6-5l-2-4a2 2 0 0 1 3-2l2 2"/>',
    record: '<circle cx="12" cy="12" r="8"/>',
    chat: '<path d="M21 11.5a8.5 8.5 0 0 1-12.5 7.5L3 21l1.8-5.5A8.5 8.5 0 1 1 21 11.5Z"/>',
    participants: '<path d="M16 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2m6-10a4 4 0 1 0 0-8 4 4 0 0 0 0 8Zm6-7.5a4 4 0 0 1 0 7.75M20 15a4 4 0 0 1 2 3.5V21"/>',
    user: '<circle cx="12" cy="8" r="4"/><path d="M5 21v-2a7 7 0 0 1 14 0v2"/>',
    volumeOff: '<path d="M11 5 6 9H3v6h3l5 4zM22 9l-6 6m0-6 6 6"/>',
    close: '<path d="m18 6-12 12M6 6l12 12"/>',
    clipboard: '<rect x="8" y="4" width="12" height="16" rx="2"/><path d="M16 4V3a1 1 0 0 0-1-1H5a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h3"/>'
};

export function meetingIcon(name) {
    const paths = ICON_PATHS[name];
    if (!paths) {
        throw new Error(`Unknown meeting icon: ${name}`);
    }

    return `<svg class="meeting-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" focusable="false">${paths}</svg>`;
}
