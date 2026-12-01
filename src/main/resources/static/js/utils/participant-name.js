const PLACEHOLDER_NAMES = new Set(['participant', 'unknown']);

export function participantDisplayName(participant) {
    const candidates = [
        participant?.userName,
        participant?.user_name,
        participant?.displayName,
        participant?.name,
        participant?.fullName,
        participant?.user?.name,
        participant?.user?.displayName,
        participant?.username,
        participant?.user?.username
    ];

    return candidates.find(name =>
        typeof name === 'string'
        && name.trim()
        && !PLACEHOLDER_NAMES.has(name.trim().toLowerCase()))?.trim() || 'Participant';
}
