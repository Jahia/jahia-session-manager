import {countByUser, errorMessage, filterSessions, formatDateTime, resultMessageKey, summarizeUserAgent} from './helpers';

describe('summarizeUserAgent', () => {
    test('names Firefox on Linux', () => {
        expect(summarizeUserAgent('Mozilla/5.0 (X11; Linux x86_64; rv:130.0) Gecko/20100101 Firefox/130.0'))
            .toBe('Firefox 130 / Linux');
    });

    test('names Chrome and not Safari for a Chrome user agent', () => {
        expect(summarizeUserAgent('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36'))
            .toBe('Chrome 128 / Windows');
    });

    test('names Edge and not Chrome for an Edge user agent', () => {
        expect(summarizeUserAgent('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36 Edg/128.0.0.0'))
            .toBe('Edge 128 / Windows');
    });

    test('names Safari on macOS and on iOS', () => {
        expect(summarizeUserAgent('Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Safari/605.1.15'))
            .toBe('Safari 17 / macOS');
        expect(summarizeUserAgent('Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1'))
            .toBe('Safari 17 / iOS');
    });

    test('keeps a short unknown user agent and shortens a long one', () => {
        expect(summarizeUserAgent('curl/8.5.0')).toBe('curl/8.5.0');
        expect(summarizeUserAgent('x'.repeat(100))).toBe(`${'x'.repeat(40)}…`);
    });

    test('returns an empty text when there is no user agent', () => {
        expect(summarizeUserAgent('')).toBe('');
        expect(summarizeUserAgent(undefined)).toBe('');
    });
});

describe('formatDateTime', () => {
    test('formats an ISO date for the locale', () => {
        expect(formatDateTime('2026-12-23T10:15:30Z', 'en')).toMatch(/2026/);
    });

    test('returns an empty text for a missing or invalid date', () => {
        expect(formatDateTime('', 'en')).toBe('');
        expect(formatDateTime('not a date', 'en')).toBe('');
    });
});

describe('filterSessions', () => {
    const sessions = [
        {ref: 'a', username: 'Alice', sourceIp: '192.0.2.10', node: 'node-a'},
        {ref: 'b', username: 'bob', sourceIp: '198.51.100.7', node: 'node-b'}
    ];

    test('returns every session when the filter is empty', () => {
        expect(filterSessions(sessions, '  ')).toBe(sessions);
        expect(filterSessions(sessions, undefined)).toBe(sessions);
    });

    test('matches the user name without case, the address and the node', () => {
        expect(filterSessions(sessions, 'ALI').map(s => s.ref)).toEqual(['a']);
        expect(filterSessions(sessions, '198.51').map(s => s.ref)).toEqual(['b']);
        expect(filterSessions(sessions, 'node-b').map(s => s.ref)).toEqual(['b']);
        expect(filterSessions(sessions, 'nobody')).toEqual([]);
    });

    test('accepts a session with a missing value', () => {
        expect(filterSessions([{ref: 'c', username: 'carol'}], 'carol')).toHaveLength(1);
    });
});

describe('countByUser', () => {
    test('counts the sessions of each user key', () => {
        expect(countByUser([{userKey: '/users/a'}, {userKey: '/users/b'}, {userKey: '/users/a'}]))
            .toEqual({'/users/a': 2, '/users/b': 1});
        expect(countByUser([])).toEqual({});
    });
});

describe('resultMessageKey', () => {
    test('maps each status to a message, and an unknown status to the failure', () => {
        expect(resultMessageKey('TERMINATED')).toBe('result.terminated');
        expect(resultMessageKey('REQUESTED')).toBe('result.requested');
        expect(resultMessageKey('PARTIAL')).toBe('result.partial');
        expect(resultMessageKey('NOT_FOUND')).toBe('result.notFound');
        expect(resultMessageKey('FORBIDDEN')).toBe('result.forbidden');
        expect(resultMessageKey('FAILED')).toBe('result.failed');
        expect(resultMessageKey(undefined)).toBe('result.failed');
    });
});

describe('errorMessage', () => {
    test('gives the message of an error', () => {
        expect(errorMessage(new Error('Permission denied'))).toBe('Permission denied');
    });

    test('gives a text for a value that is not an error', () => {
        expect(errorMessage('403')).toBe('403');
        expect(errorMessage(undefined)).toBe('undefined');
    });
});
