const BROWSERS = [
    // The order matters: Edge and Opera also contain "Chrome", and Chrome also contains "Safari".
    [/Edg(?:e|A|iOS)?\/(\d+)/, 'Edge'],
    [/OPR\/(\d+)/, 'Opera'],
    [/Firefox\/(\d+)/, 'Firefox'],
    [/Chrome\/(\d+)/, 'Chrome'],
    [/Version\/(\d+)[.\d]* (?:Mobile\/\S+ )?Safari/, 'Safari']
];

const SYSTEMS = [
    [/Windows NT/, 'Windows'],
    [/Android/, 'Android'],
    [/iPhone|iPad|iPod/, 'iOS'],
    [/Mac OS X/, 'macOS'],
    [/Linux/, 'Linux']
];

/**
 * A short name for a user agent, for example "Firefox 130 on Linux". The page keeps the full
 * value next to it: a client chooses its user agent, so this name is a hint and not a proof.
 */
export const summarizeUserAgent = userAgent => {
    if (!userAgent) {
        return '';
    }

    const browser = BROWSERS.map(([pattern, name]) => {
        const match = pattern.exec(userAgent);
        return match ? `${name} ${match[1]}` : null;
    }).find(Boolean);
    const system = SYSTEMS.find(([pattern]) => pattern.test(userAgent));
    if (!browser) {
        return userAgent.length > 40 ? `${userAgent.slice(0, 40)}…` : userAgent;
    }

    return system ? `${browser} / ${system[1]}` : browser;
};

export const formatDateTime = (iso, locale) => {
    const date = new Date(iso);
    if (!iso || Number.isNaN(date.getTime())) {
        return '';
    }

    return new Intl.DateTimeFormat(locale, {dateStyle: 'medium', timeStyle: 'medium'}).format(date);
};

/** Keeps the sessions whose user name, address or node contains the text. */
export const filterSessions = (sessions, text) => {
    const needle = (text || '').trim().toLowerCase();
    if (!needle) {
        return sessions;
    }

    return sessions.filter(session => [session.username, session.sourceIp, session.node]
        .some(value => (value || '').toLowerCase().includes(needle)));
};

/** The number of sessions of each user key. */
export const countByUser = sessions => sessions.reduce(
    (counts, session) => ({...counts, [session.userKey]: (counts[session.userKey] || 0) + 1}), {});

/** The translation key of the message for the result of a mutation. */
export const resultMessageKey = status => {
    switch (status) {
        case 'TERMINATED': return 'result.terminated';
        case 'REQUESTED': return 'result.requested';
        case 'PARTIAL': return 'result.partial';
        case 'NOT_FOUND': return 'result.notFound';
        case 'FORBIDDEN': return 'result.forbidden';
        default: return 'result.failed';
    }
};

/** The message of an error, for the console. A promise can reject with a value that is not an error. */
export const errorMessage = error => (error instanceof Error ? error.message : String(error));
