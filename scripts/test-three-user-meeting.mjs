import { chromium } from 'playwright';

const REQUIRED_ENV = [
    'MEET_BASE_URL',
    'MEET_USER_A',
    'MEET_PASSWORD_A',
    'MEET_USER_B',
    'MEET_PASSWORD_B',
    'MEET_USER_C',
    'MEET_PASSWORD_C'
];
const LOGIN_TIMEOUT_MS = 30_000;
const MEETING_TIMEOUT_MS = Number(process.env.MEETING_TIMEOUT_MS || 60_000);
const MEDIA_TIMEOUT_MS = Number(process.env.MEDIA_TIMEOUT_MS || 45_000);

function readConfig() {
    const missing = REQUIRED_ENV.filter(name => !process.env[name]);
    if (missing.length) {
        throw new Error(`Set the required environment variables: ${missing.join(', ')}`);
    }

    const users = ['A', 'B', 'C'].map((suffix, index) => ({
        label: index === 0 ? 'Host' : `Participant ${index}`,
        identifier: process.env[`MEET_USER_${suffix}`].trim(),
        password: process.env[`MEET_PASSWORD_${suffix}`]
    }));
    const identifiers = users.map(user => user.identifier.toLowerCase());
    if (new Set(identifiers).size !== users.length) {
        throw new Error('MEET_USER_A, MEET_USER_B, and MEET_USER_C must be three different accounts.');
    }

    const baseUrl = new URL(process.env.MEET_BASE_URL);
    if (!['http:', 'https:'].includes(baseUrl.protocol)) {
        throw new Error('MEET_BASE_URL must use HTTP or HTTPS.');
    }
    if (baseUrl.protocol === 'http:' && !['localhost', '127.0.0.1', '[::1]'].includes(baseUrl.hostname)) {
        throw new Error('Use HTTPS for non-localhost URLs so browser media capture and sign-in stay secure.');
    }

    return { baseUrl, users };
}

function attachDiagnostics(page, label, diagnostics) {
    page.on('pageerror', error => diagnostics.push(`[${label}] page error: ${error.message}`));
    page.on('console', message => {
        if (message.type() === 'error') diagnostics.push(`[${label}] console: ${message.text()}`);
    });
}

async function login(page, config, user) {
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
        throw new Error(`${user.label} login failed or timed out.${errorMessage ? ` ${errorMessage.trim()}` : ''}`);
    }
}

async function createMeeting(page) {
    await page.locator('#btn-instant-meet').click();
    await page.waitForFunction(
        () => /^#\/room\/[^/]+$/.test(location.hash),
        null,
        { timeout: MEETING_TIMEOUT_MS }
    );
    const match = page.url().match(/#\/room\/([^/]+)$/);
    if (!match) throw new Error('Host created a meeting, but its room ID could not be read from the URL.');
    return decodeURIComponent(match[1]);
}

async function requestToJoin(page, baseUrl, meetingId, user) {
    const lobbyUrl = new URL(baseUrl);
    lobbyUrl.hash = `/room/${encodeURIComponent(meetingId)}/lobby`;
    await page.goto(lobbyUrl.href);
    const joinButton = page.locator('#btn-join-meeting');
    await joinButton.waitFor({ state: 'visible', timeout: LOGIN_TIMEOUT_MS });
    await joinButton.click();

    await page.waitForFunction(
        () => /^#\/room\/[^/]+$/.test(location.hash) || document.querySelector('#btn-join-meeting')?.textContent.includes('Waiting for host'),
        null,
        { timeout: MEETING_TIMEOUT_MS }
    );

    const inRoom = await page.evaluate(() => /^#\/room\/[^/]+$/.test(location.hash));
    if (!inRoom) console.log(`${user.label} is waiting for host admission.`);
}

async function admitWaitingParticipants(hostPage, participantPages, participantUsers) {
    const deadline = Date.now() + MEETING_TIMEOUT_MS;
    for (const [index, participantPage] of participantPages.entries()) {
        while (Date.now() < deadline) {
            if (/^#\/room\/[^/]+$/.test(new URL(participantPage.url()).hash)) break;
            const drawer = hostPage.locator('#participants-drawer-container');
            const drawerIsHidden = await drawer.evaluate(element => element.classList.contains('hidden')).catch(() => true);
            if (drawerIsHidden) {
                await hostPage.locator('#btn-participants').click();
            }
            const admitButton = hostPage.locator('#waiting-list .btn-admit').first();
            if (await admitButton.isVisible().catch(() => false)) {
                await admitButton.click();
                await participantPage.waitForFunction(
                    () => /^#\/room\/[^/]+$/.test(location.hash),
                    null,
                    { timeout: MEETING_TIMEOUT_MS }
                ).catch(() => {});
                continue;
            }
            await new Promise(resolve => setTimeout(resolve, 300));
        }

        if (!/^#\/room\/[^/]+$/.test(new URL(participantPage.url()).hash)) {
            throw new Error(`Host did not admit ${participantUsers[index].label} before the timeout.`);
        }
    }
}

async function waitForThreeParticipants(pages) {
    const deadline = Date.now() + MEDIA_TIMEOUT_MS;
    let counts = [];
    while (Date.now() < deadline) {
        counts = await Promise.all(pages.map(page => page.locator('#video-cards-grid .video-tile').count()));
        if (counts.every(count => count >= 3)) return counts;
        await new Promise(resolve => setTimeout(resolve, 750));
    }
    throw new Error(`Expected three participant tiles in every room, got: ${counts.join(', ')}`);
}

async function main() {
    const config = readConfig();
    const browser = await chromium.launch({
        headless: process.env.MEET_HEADLESS !== 'false',
        args: ['--use-fake-device-for-media-stream', '--use-fake-ui-for-media-stream']
    });
    const contexts = [];
    const diagnostics = [];

    try {
        const pages = [];
        for (const user of config.users) {
            const context = await browser.newContext({
                ignoreHTTPSErrors: true,
                permissions: ['camera', 'microphone']
            });
            contexts.push(context);
            const page = await context.newPage();
            attachDiagnostics(page, user.label, diagnostics);
            pages.push(page);
        }

        await login(pages[0], config, config.users[0]);
        const meetingId = await createMeeting(pages[0]);
        console.log(`Host created meeting ${meetingId}.`);

        for (let index = 1; index < config.users.length; index += 1) {
            await login(pages[index], config, config.users[index]);
            await requestToJoin(pages[index], config.baseUrl, meetingId, config.users[index]);
            await admitWaitingParticipants(pages[0], pages.slice(1, index + 1), config.users.slice(1, index + 1));
            console.log(`${config.users[index].label} joined.`);
        }

        const tileCounts = await waitForThreeParticipants(pages);
        console.table(pages.map((_, index) => ({
            user: config.users[index].label,
            participantTiles: tileCounts[index]
        })));
        console.log('PASS: three separate users logged in, one created the meeting, and all three entered the room.');
    } catch (error) {
        console.error('FAIL:', error.message);
        if (error.message.includes("Executable doesn't exist")) {
            console.error('Install Chromium once with: npx playwright install chromium');
        }
        if (diagnostics.length) {
            console.error('Browser diagnostics:\n' + diagnostics.slice(-60).join('\n'));
        }
        process.exitCode = 1;
    } finally {
        await Promise.all(contexts.map(context => context.close()));
        await browser.close();
    }
}

main().catch(error => {
    console.error(error.message);
    process.exitCode = 1;
});
