import { mkdtemp, rm, writeFile } from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import readline from 'node:readline/promises';
import { stdin, stdout } from 'node:process';
import { chromium } from 'playwright';

const REQUIRED_ENV = [
    'MEET_BASE_URL',
    'MEET_ID',
    'MEET_USER_A',
    'MEET_PASSWORD_A',
    'MEET_USER_B',
    'MEET_PASSWORD_B'
];
const MEDIA_TIMEOUT_MS = Number(process.env.MEDIA_TIMEOUT_MS || 45_000);
const LOGIN_TIMEOUT_MS = 20_000;

function readConfig() {
    const missing = REQUIRED_ENV.filter(name => !process.env[name]);
    if (missing.length) {
        throw new Error(`Set the required environment variables: ${missing.join(', ')}`);
    }

    if (process.env.MEET_USER_A.trim().toLowerCase() === process.env.MEET_USER_B.trim().toLowerCase()) {
        throw new Error('Use two different accounts; the SFU suppresses self-subscriptions.');
    }

    const baseUrl = new URL(process.env.MEET_BASE_URL);
    if (!['http:', 'https:'].includes(baseUrl.protocol)) {
        throw new Error('MEET_BASE_URL must use HTTP or HTTPS.');
    }
    if (baseUrl.protocol === 'http:' && !['localhost', '127.0.0.1', '[::1]'].includes(baseUrl.hostname)) {
        throw new Error('Use HTTPS for non-localhost URLs so browser media capture and sign-in stay secure.');
    }

    return {
        baseUrl,
        meetingId: process.env.MEET_ID.trim(),
        users: [
            { label: 'Participant A', identifier: process.env.MEET_USER_A, password: process.env.MEET_PASSWORD_A },
            { label: 'Participant B', identifier: process.env.MEET_USER_B, password: process.env.MEET_PASSWORD_B }
        ]
    };
}

function makeToneWav(durationSeconds = 12, sampleRate = 48_000) {
    const sampleCount = durationSeconds * sampleRate;
    const dataSize = sampleCount * 2;
    const wav = Buffer.alloc(44 + dataSize);
    wav.write('RIFF', 0);
    wav.writeUInt32LE(36 + dataSize, 4);
    wav.write('WAVE', 8);
    wav.write('fmt ', 12);
    wav.writeUInt32LE(16, 16);
    wav.writeUInt16LE(1, 20);
    wav.writeUInt16LE(1, 22);
    wav.writeUInt32LE(sampleRate, 24);
    wav.writeUInt32LE(sampleRate * 2, 28);
    wav.writeUInt16LE(2, 32);
    wav.writeUInt16LE(16, 34);
    wav.write('data', 36);
    wav.writeUInt32LE(dataSize, 40);

    for (let i = 0; i < sampleCount; i++) {
        const envelope = Math.min(1, i / 4800, (sampleCount - i) / 4800);
        const sample = Math.round(7_000 * envelope * Math.sin(2 * Math.PI * 440 * i / sampleRate));
        wav.writeInt16LE(sample, 44 + i * 2);
    }
    return wav;
}

async function installMediaProbe(page) {
    await page.addInitScript(() => {
        const NativePeerConnection = window.RTCPeerConnection;
        const probe = { connections: [], addedTracks: [], receivedTracks: [] };
        window.__meetingMediaProbe = probe;

        class ProbedPeerConnection extends NativePeerConnection {
            constructor(...args) {
                super(...args);
                probe.connections.push(this);
                this.addEventListener('track', event => {
                    probe.receivedTracks.push({
                        kind: event.track.kind,
                        id: event.track.id,
                        mid: event.transceiver?.mid,
                        readyState: event.track.readyState
                    });
                });
            }

            addTrack(track, ...args) {
                probe.addedTracks.push({
                    kind: track.kind,
                    id: track.id,
                    enabled: track.enabled,
                    readyState: track.readyState
                });
                return super.addTrack(track, ...args);
            }
        }

        window.RTCPeerConnection = ProbedPeerConnection;
    });
}

function attachConsoleCapture(page, label, captured) {
    page.on('console', message => {
        const text = message.text();
        if (/audio|video|SFU|track|connection|error|failed/i.test(text)) {
            captured.push(`[${label}] ${message.type()}: ${text}`);
        }
    });
    page.on('pageerror', error => captured.push(`[${label}] page error: ${error.message}`));
}

async function loginAndJoin(page, config, user) {
    const loginUrl = new URL(config.baseUrl);
    loginUrl.hash = '/login';
    await page.goto(loginUrl.href);
    await page.locator('#login-identifier').fill(user.identifier);
    await page.locator('#login-password').fill(user.password);
    await page.locator('#form-login button[type="submit"]').click();
    try {
        await page.waitForFunction(() => location.hash === '#/home', null, { timeout: LOGIN_TIMEOUT_MS });
    } catch {
        const errorMessage = await page.locator('#toast-container').innerText().catch(() => '');
        throw new Error(`${user.label} sign-in failed or timed out.${errorMessage ? ` ${errorMessage.trim()}` : ''}`);
    }

    const lobbyUrl = new URL(config.baseUrl);
    lobbyUrl.hash = `/room/${encodeURIComponent(config.meetingId)}/lobby`;
    await page.goto(lobbyUrl.href);
    const joinButton = page.locator('#btn-join-meeting');
    await joinButton.waitFor({ state: 'visible', timeout: LOGIN_TIMEOUT_MS });
    await joinButton.click();

    await page.waitForFunction(
        () => /^#\/room\/[^/]+$/.test(location.hash),
        null,
        { timeout: LOGIN_TIMEOUT_MS }
    ).catch(() => {
        throw new Error(
            `${user.label} did not enter the meeting. Check the meeting ID and admit the participant if the room uses a waiting room.`
        );
    });
}

async function collectMediaState(page) {
    return page.evaluate(async () => {
        const probe = window.__meetingMediaProbe;
        const statsByConnection = await Promise.all(probe.connections.map(async (connection, index) => {
            if (connection.connectionState === 'closed') {
                return { index, connectionState: 'closed', inbound: [], outbound: [] };
            }
            const report = await connection.getStats();
            const inbound = [];
            const outbound = [];
            for (const stat of report.values()) {
                const kind = stat.kind || stat.mediaType;
                if (stat.type === 'inbound-rtp' && (kind === 'audio' || kind === 'video')) {
                    inbound.push({
                        kind,
                        bytesReceived: stat.bytesReceived || 0,
                        packetsReceived: stat.packetsReceived || 0,
                        framesDecoded: stat.framesDecoded || 0,
                        totalAudioEnergy: stat.totalAudioEnergy || 0
                    });
                } else if (stat.type === 'outbound-rtp' && (kind === 'audio' || kind === 'video')) {
                    outbound.push({
                        kind,
                        bytesSent: stat.bytesSent || 0,
                        packetsSent: stat.packetsSent || 0,
                        framesEncoded: stat.framesEncoded || 0
                    });
                }
            }
            return { index, connectionState: connection.connectionState, inbound, outbound };
        }));

        return {
            addedTracks: probe.addedTracks,
            receivedTracks: probe.receivedTracks,
            statsByConnection,
            remoteAudioElements: Array.from(document.querySelectorAll('audio[data-sfu-remote-audio="true"]')).map(element => ({
                peerId: element.dataset.peerId,
                paused: element.paused,
                muted: element.muted,
                volume: element.volume,
                currentTime: element.currentTime,
                readyState: element.readyState,
                audioTracks: element.srcObject?.getAudioTracks().map(track => ({
                    id: track.id,
                    enabled: track.enabled,
                    muted: track.muted,
                    readyState: track.readyState
                })) || []
            })),
            remoteVideos: Array.from(document.querySelectorAll('.video-tile:not(#tile-local) video')).map(video => ({
                paused: video.paused,
                width: video.videoWidth,
                height: video.videoHeight,
                videoTracks: video.srcObject?.getVideoTracks().map(track => ({
                    enabled: track.enabled,
                    muted: track.muted,
                    readyState: track.readyState
                })) || []
            }))
        };
    });
}

function mediaChecks(state) {
    const sum = (items, key) => items.reduce((total, item) => total + item[key], 0);
    const audioOut = state.statsByConnection.flatMap(connection => connection.outbound)
        .filter(stat => stat.kind === 'audio');
    const videoOut = state.statsByConnection.flatMap(connection => connection.outbound)
        .filter(stat => stat.kind === 'video');
    const audioIn = state.statsByConnection.flatMap(connection => connection.inbound)
        .filter(stat => stat.kind === 'audio');
    const videoIn = state.statsByConnection.flatMap(connection => connection.inbound)
        .filter(stat => stat.kind === 'video');
    const activeAudioElements = state.remoteAudioElements.filter(element =>
        !element.paused && !element.muted && element.volume > 0 && element.currentTime > 0
        && element.audioTracks.some(track => track.enabled && track.readyState === 'live'));
    const renderedRemoteVideos = state.remoteVideos.filter(video =>
        video.width > 0 && video.height > 0
        && video.videoTracks.some(track => track.readyState === 'live'));

    return {
        localAudioTrackAdded: state.addedTracks.some(track => track.kind === 'audio' && track.readyState === 'live'),
        localVideoTrackAdded: state.addedTracks.some(track => track.kind === 'video' && track.readyState === 'live'),
        remoteAudioTrackReceived: state.receivedTracks.some(track => track.kind === 'audio'),
        remoteVideoTrackReceived: state.receivedTracks.some(track => track.kind === 'video'),
        audioSent: sum(audioOut, 'bytesSent'),
        videoSent: sum(videoOut, 'bytesSent'),
        audioReceived: sum(audioIn, 'bytesReceived'),
        videoReceived: sum(videoIn, 'bytesReceived'),
        audioDecodedEnergy: sum(audioIn, 'totalAudioEnergy'),
        videoFramesDecoded: sum(videoIn, 'framesDecoded'),
        playingRemoteAudioElements: activeAudioElements.length,
        renderedRemoteVideos: renderedRemoteVideos.length
    };
}

function passed(checks) {
    return checks.localAudioTrackAdded
        && checks.localVideoTrackAdded
        && checks.remoteAudioTrackReceived
        && checks.remoteVideoTrackReceived
        && checks.audioSent > 0
        && checks.videoSent > 0
        && checks.audioReceived > 0
        && checks.videoReceived > 0
        && checks.audioDecodedEnergy > 0
        && checks.videoFramesDecoded > 0
        && checks.playingRemoteAudioElements > 0
        && checks.renderedRemoteVideos > 0;
}

async function maybeEnableAudio(page) {
    const button = page.locator('#btn-enable-meeting-audio');
    if (await button.isVisible().catch(() => false)) {
        await button.click();
    }
}

async function waitForMedia(pageA, pageB) {
    const deadline = Date.now() + MEDIA_TIMEOUT_MS;
    let states;
    while (Date.now() < deadline) {
        await Promise.all([maybeEnableAudio(pageA), maybeEnableAudio(pageB)]);
        states = await Promise.all([collectMediaState(pageA), collectMediaState(pageB)]);
        if (states.every(state => passed(mediaChecks(state)))) {
            return states;
        }
        await new Promise(resolve => setTimeout(resolve, 1_000));
    }
    throw new Error(`Timed out waiting for bidirectional audio/video. Latest media state:\n${JSON.stringify(
        states.map(mediaChecks), null, 2
    )}`);
}

async function main() {
    const config = readConfig();
    const tempDirectory = await mkdtemp(path.join(os.tmpdir(), 'meet-media-test-'));
    const audioFile = path.join(tempDirectory, 'test-tone.wav');
    let browser;
    const contexts = [];
    const diagnostics = [];

    try {
        await writeFile(audioFile, makeToneWav());
        browser = await chromium.launch({
            headless: false,
            args: [
                '--use-fake-device-for-media-stream',
                '--use-fake-ui-for-media-stream',
                `--use-file-for-fake-audio-capture=${audioFile}`
            ]
        });

        const pages = [];
        for (const user of config.users) {
            const context = await browser.newContext({
                ignoreHTTPSErrors: true,
                permissions: ['camera', 'microphone']
            });
            contexts.push(context);
            const page = await context.newPage();
            await installMediaProbe(page);
            attachConsoleCapture(page, user.label, diagnostics);
            pages.push(page);
        }

        console.log('Opening two isolated browser sessions for two different meeting participants.');
        await loginAndJoin(pages[0], config, config.users[0]);
        await loginAndJoin(pages[1], config, config.users[1]);
        const states = await waitForMedia(pages[0], pages[1]);
        const results = states.map(mediaChecks);
        console.table(results.map((result, index) => ({ participant: config.users[index].label, ...result })));
        console.log('PASS: both original microphone/camera tracks send, remote audio/video arrives, and the browser plays/renders it.');
        console.log('The browser windows will remain open so you can listen to the synthetic 440 Hz test tone.');
        console.log('Press Enter here to close both test sessions.');
        const prompt = readline.createInterface({ input: stdin, output: stdout });
        await prompt.question('');
        prompt.close();
    } catch (error) {
        console.error('FAIL:', error.message);
        if (error.message.includes("Executable doesn't exist")) {
            console.error('Install the test browser once with: npx playwright install chromium');
        }
        if (diagnostics.length) {
            console.error('Relevant browser diagnostics:\n' + diagnostics.slice(-80).join('\n'));
        }
        if (browser) {
            console.error('The browser windows remain open for inspection. Press Enter to close them.');
            const prompt = readline.createInterface({ input: stdin, output: stdout });
            await prompt.question('');
            prompt.close();
        }
        process.exitCode = 1;
    } finally {
        await Promise.all(contexts.map(context => context.close()));
        if (browser) {
            await browser.close();
        }
        await rm(tempDirectory, { recursive: true, force: true });
    }
}

main().catch(error => {
    console.error(error.message);
    process.exitCode = 1;
});
