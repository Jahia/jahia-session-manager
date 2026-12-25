import gql from 'graphql-tag';
import {faker} from '@faker-js/faker';

/** The role that the module ships: `administrationAccess` and `sessionManagerAdmin`. */
export const ROLE_NAME = 'session-manager-administrator';
export const ADMIN_PATH = '/jahia/administration/sessionManager';

/** A password for a throwaway user of one run. No fixed password is in the repository. */
export const newPassword = (): string => `Cy${faker.string.alphanumeric(24)}9a`;

export const SESSIONS = gql`
    query SessionManagerSessions($user: String) {
        sessionManager {
            status {
                node
                clusterWide
                distributedSessions
                truncated
            }
            sessions(user: $user) {
                ref
                userKey
                username
                creationTime
                lastAccessTime
                maxInactiveSeconds
                sourceIp
                userAgent
                node
                current
            }
        }
    }
`;

export const TERMINATE_SESSION = gql`
    mutation SessionManagerTerminateSession($ref: String!) {
        sessionManager {
            terminateSession(ref: $ref) {
                status
                count
            }
        }
    }
`;

export const TERMINATE_USER_SESSIONS = gql`
    mutation SessionManagerTerminateUserSessions($userKey: String!) {
        sessionManager {
            terminateUserSessions(userKey: $userKey) {
                status
                count
            }
        }
    }
`;

export interface Session {
    ref: string
    userKey: string
    username: string
    creationTime: string
    lastAccessTime: string
    maxInactiveSeconds: number
    sourceIp: string
    userAgent: string
    node: string
    current: boolean
}

export interface LoginResult {
    status: number
    cookies: string
}

interface GraphQLResult {
    data?: { sessionManager?: Record<string, unknown> | null } | null
    graphQLErrors?: Array<{ message: string }>
    errors?: Array<{ message: string }>
}

export const errorsOf = (result: unknown): Array<{ message: string }> => {
    const r = result as GraphQLResult;
    return r.graphQLErrors ?? r.errors ?? [];
};

export const messagesOf = (result: unknown): string =>
    errorsOf(result)
        .map(e => e.message)
        .join(' ');

/** Signs a user in from Node, with cookies of its own. */
export const signIn = (
    username: string,
    password: string,
    options: { rememberMe?: boolean; userAgent?: string } = {}
): Cypress.Chainable<LoginResult> =>
    cy.task<LoginResult>('sessionLogin', {username, password, ...options}).then(login => {
        expect(login.status, `sign-in of ${username}`).to.eq(200);
        // The length, not the value: a cookie of a session must not be in the log of the tests.
        expect(login.cookies.length, 'length of the session cookies').to.be.greaterThan(0);
        return login;
    });

/** The name of the user who has every permission. */
export const ROOT_USERNAME = 'root';

/**
 * Signs `root` in from Node, with cookies of its own.
 *
 * The command log does not show this task, because its arguments hold the password of `root`.
 * The test that calls this function must end the session: see `endSessionsOfUsers`.
 */
export const signInAsRoot = (userAgent: string): Cypress.Chainable<LoginResult> =>
    cy
        .task<LoginResult>(
            'sessionLogin',
            {username: ROOT_USERNAME, password: Cypress.env('SUPER_USER_PASSWORD'), userAgent},
            {log: false}
        )
        .then(login => {
            expect(login.status, 'sign-in of root').to.eq(200);
            expect(login.cookies.length, 'length of the session cookies').to.be.greaterThan(0);
            return login;
        });

export const isSignedIn = (cookies: string): Cypress.Chainable<boolean> =>
    cy.task<boolean>('sessionIsSignedIn', {cookies});

/** The sessions of one user, as the current Apollo client sees them. */
export const sessionsOf = (username: string): Cypress.Chainable<Session[]> =>
    cy.apollo({query: SESSIONS, variables: {user: username}, fetchPolicy: 'no-cache'}).then((result: unknown) => {
        expect(errorsOf(result), 'errors of the list').to.have.length(0);
        const data = (result as { data: { sessionManager: { sessions: Session[] } } }).data;
        return data.sessionManager.sessions.filter(session => session.username === username);
    });

export const terminateSession = (ref: string): Cypress.Chainable<{ status: string; count: number }> =>
    cy
        .apollo({mutation: TERMINATE_SESSION, variables: {ref}, errorPolicy: 'all'})
        .then(
            (result: unknown) =>
                (result as { data: { sessionManager: { terminateSession: { status: string; count: number } } } }).data
                    .sessionManager.terminateSession
        );

export const terminateUserSessions = (userKey: string): Cypress.Chainable<{ status: string; count: number }> =>
    cy
        .apollo({mutation: TERMINATE_USER_SESSIONS, variables: {userKey}, errorPolicy: 'all'})
        .then(
            (result: unknown) =>
                (
                    result as {
                        data: { sessionManager: { terminateUserSessions: { status: string; count: number } } }
                    }
                ).data.sessionManager.terminateUserSessions
        );

/**
 * Ends every session of the given users, as `root`.
 *
 * A Jahia license limits the number of signed-in users, and each session counts until it ends.
 * A test that leaves its sessions makes a later sign-in fail, so each spec calls this function
 * after each test. The Apollo client stays `root` after the call.
 */
export const endSessionsOfUsers = (usernames: string[]): void => {
    cy.apolloClient();
    cy.apollo({query: SESSIONS, fetchPolicy: 'no-cache'}).then((result: unknown) => {
        const data = (result as { data: { sessionManager: { sessions: Session[] } } }).data;
        const userKeys = data.sessionManager.sessions
            .filter(session => usernames.includes(session.username))
            .map(session => session.userKey);
        Array.from(new Set(userKeys)).forEach(userKey => terminateUserSessions(userKey));
    });
};

export interface SignInOptions {
    rememberMe?: boolean;
    userAgent?: string;
}

/** Signs a user in once for each set of options, in order, and yields the results. */
export const signInAll = (
    username: string,
    password: string,
    options: SignInOptions[]
): Cypress.Chainable<LoginResult[]> => {
    const results: LoginResult[] = [];
    options.forEach(option => {
        signIn(username, password, option).then(login => {
            results.push(login);
        });
    });
    return cy.wrap(results, {log: false});
};

export const withUserAgent = (sessions: Session[], userAgent: string): Session =>
    sessions.find(session => session.userAgent === userAgent);

export const refsOf = (sessions: Session[]): string[] => sessions.map(session => session.ref);

/** The key of a user who has at least one session. */
export const userKeyOf = (username: string): Cypress.Chainable<string> =>
    sessionsOf(username).then(sessions => sessions[0].userKey);

export const endAllSessionsOf = (username: string): Cypress.Chainable<{status: string; count: number}> =>
    userKeyOf(username).then(userKey => terminateUserSessions(userKey));

/**
 * Counts the cookie values that a text contains. The function returns a number, and not the
 * values, so that a failed assertion does not print a cookie of a session.
 */
export const countCookieValuesIn = (cookies: string, text: string): number =>
    cookies
        .split('; ')
        .map(cookie => cookie.slice(cookie.indexOf('=') + 1))
        .filter(value => value.length >= 16)
        .filter(value => text.includes(value) || text.includes(value.split('.')[0]))
        .length;

/** Two times of a user node in one workspace, each in milliseconds, or `missing`. */
export interface UserNodeTimes {
    /** Jahia refuses a session of the user that started before this time. */
    invalidateSessionTime: string
    /** The last time that Jahia published the user node. */
    lastPublished: string
}

export interface UserNodeTimesByWorkspace {
    default: UserNodeTimes
    live: UserNodeTimes
}

/**
 * Reads two times of the node of a user, in the default and in the live workspace.
 *
 * A Groovy script reads them in a system session, through the provisioning API. Its result holds
 * these times and nothing else.
 */
export const userNodeTimesOf = (username: string): Cypress.Chainable<UserNodeTimesByWorkspace> =>
    cy.executeGroovy('groovy/readUserNodeTimes.groovy', {USER_NAME: username}).then((result: unknown) => {
        expect(result, 'result of the Groovy script').to.be.a('string');
        return JSON.parse(result as string) as UserNodeTimesByWorkspace;
    });

/**
 * The lines that the module wrote in the Jahia log for the security events of one actor, the most
 * recent last. A Groovy script reads the log through the provisioning API.
 */
export const securityEventsOf = (actor: string): Cypress.Chainable<string[]> =>
    cy.executeGroovy('groovy/readSecurityEvents.groovy', {ACTOR_NAME: actor}).then((result: unknown) => {
        expect(result, 'result of the Groovy script').to.be.a('string');
        const parsed = JSON.parse(result as string) as {found: boolean, lines: string[]};
        expect(parsed.found, 'the Jahia log file').to.eq(true);
        return parsed.lines;
    });

/**
 * Waits for a security event of one actor whose log line holds every given text, and yields
 * that line. The module writes the line before it answers, and the log can flush it a moment later.
 */
export const securityEventWith = (actor: string, texts: string[], attempts = 10): Cypress.Chainable<string> =>
    securityEventsOf(actor).then(lines => {
        const line = lines.find(candidate => texts.every(text => candidate.includes(text)));
        if (line !== undefined || attempts <= 1) {
            expect(line, `security event of ${actor} with ${texts.join(', ')}`).to.not.be.undefined;
            return cy.wrap(line as string);
        }

        // eslint-disable-next-line cypress/no-unnecessary-waiting
        return cy.wait(500).then(() => securityEventWith(actor, texts, attempts - 1));
    });

/** Checks that a value is a time in milliseconds, and yields it as a number. */
export const timeOf = (value: string, name: string): number => {
    expect(value, name).to.match(/^\d+$/);
    return Number(value);
};
