import {createUser, deleteUser, grantRoles} from '@jahia/cypress';
import {
    countCookieValuesIn,
    endAllSessionsOf,
    endSessionsOfUsers,
    isSignedIn,
    messagesOf,
    newPassword,
    refsOf,
    ROLE_NAME,
    sessionsOf,
    signIn,
    signInAll,
    TERMINATE_SESSION,
    terminateSession,
    terminateUserSessions,
    timeOf,
    userNodeTimesOf,
    withUserAgent
} from '../support/sessionManager';

/**
 * The list of the sessions, and the two actions that end sessions, through the GraphQL API.
 *
 * The administrator of these tests has the role of the module and nothing else: `root` holds every
 * permission, so a test as `root` proves nothing about the permission.
 */
describe('Session manager: list and end sessions', () => {
    const ADMIN = 'smAdmin';
    const USER = 'smUser';
    const PASSWORD = newPassword();
    const SHA_256 = /^[0-9a-f]{64}$/;

    before(() => {
        // A run that stopped early leaves its users, with a password that this run does not know.
        endSessionsOfUsers([ADMIN, USER]);
        [ADMIN, USER].forEach(name => deleteUser(name));
        createUser(ADMIN, PASSWORD);
        createUser(USER, PASSWORD);
        grantRoles('/', [ROLE_NAME], ADMIN, 'USER');
    });

    beforeEach(() => {
        cy.apolloClient({username: ADMIN, password: PASSWORD});
    });

    // Each test starts with no session of the test users, and leaves none.
    afterEach(() => {
        endSessionsOfUsers([ADMIN, USER]);
    });

    after(() => {
        cy.apolloClient();
        deleteUser(ADMIN);
        deleteUser(USER);
    });

    it('lists a session with its client details, and never with its ID', () => {
        signIn(USER, PASSWORD, {userAgent: 'cypress-device-one'}).then(login => {
            sessionsOf(USER).then(sessions => {
                expect(sessions, 'sessions of the user').to.have.length(1);
                const [session] = sessions;
                expect(session.ref, 'reference').to.match(SHA_256);
                expect(session.userAgent).to.eq('cypress-device-one');
                expect(session.sourceIp, 'address of the client').to.not.be.empty;
                expect(session.node, 'node').to.not.be.empty;
                expect(session.userKey).to.match(/^\/users\/.*smUser$/);
                expect(Date.parse(session.creationTime), 'creation time').to.be.greaterThan(0);
                expect(Date.parse(session.lastAccessTime)).to.be.at.least(Date.parse(session.creationTime));

                // No value of a cookie of the session is in the answer: only its hash is.
                const found = countCookieValuesIn(login.cookies, JSON.stringify(sessions));
                expect(found, 'cookie values in the answer of the API').to.eq(0);
            });
        });
    });

    it('ends one session, and leaves the other session of the user', () => {
        const devices = [{userAgent: 'cypress-device-one'}, {userAgent: 'cypress-device-two'}];
        signInAll(USER, PASSWORD, devices).then(([first, second]) => {
            sessionsOf(USER).then(sessions => {
                expect(sessions).to.have.length(2);
                const target = withUserAgent(sessions, 'cypress-device-one');
                const other = withUserAgent(sessions, 'cypress-device-two');
                expect(target.ref, 'two different references').to.not.eq(other.ref);
                terminateSession(target.ref).should('deep.include', {status: 'TERMINATED', count: 1});
                isSignedIn(first.cookies).should('eq', false);
                isSignedIn(second.cookies).should('eq', true);
                // The reference identifies the session: the client details follow the last request.
                sessionsOf(USER).then(refsOf).should('deep.eq', [other.ref]);
            });
        });
    });

    it('ends all the sessions of a user, a "remember me" cookie included', () => {
        signInAll(USER, PASSWORD, [{}, {rememberMe: true}]).then(([first, remembered]) => {
            // The "remember me" cookie is the second cookie of this sign-in.
            expect(remembered.cookies.split('; ').length, 'cookies with "remember me"').to.be.greaterThan(
                first.cookies.split('; ').length
            );
            endAllSessionsOf(USER).should('deep.include', {status: 'TERMINATED', count: 2});
            isSignedIn(first.cookies).should('eq', false);
            // Without the cancellation of its key, the cookie signs the user in again here.
            isSignedIn(remembered.cookies).should('eq', false);
            sessionsOf(USER).should('have.length', 0);
        });
    });

    // The administrator of this test is not `root`, and has no right to edit the node of a user.
    // Jahia reads the time in the live workspace first, and publishes a user node after each
    // change in the default workspace: that publication must work for this administrator too.
    it('writes the end of the sessions in both workspaces, and Jahia publishes the user node', () => {
        signIn(USER, PASSWORD);
        sessionsOf(USER).then(sessions => {
            expect(sessions, 'sessions of the user').to.have.length(1);
            const [session] = sessions;
            const opened = Date.parse(session.creationTime);
            terminateUserSessions(session.userKey).should('deep.include', {status: 'TERMINATED', count: 1});
            userNodeTimesOf(USER).then(times => {
                const inDefault = timeOf(times.default.invalidateSessionTime, 'time in the default workspace');
                const inLive = timeOf(times.live.invalidateSessionTime, 'time in the live workspace');
                // Jahia refuses a session that started before this time.
                expect(inDefault, 'time in the default workspace').to.be.greaterThan(opened);
                expect(inLive, 'time in the live workspace').to.be.greaterThan(opened);
                expect(inLive, 'the same time in both workspaces').to.eq(inDefault);
                // A publication that fails leaves the earlier publication time in the default workspace.
                const published = timeOf(times.default.lastPublished, 'publication time of the user node');
                expect(published, 'publication time of the user node').to.be.greaterThan(opened);
            });
        });
    });

    it('lets the user sign in again after the end of all the sessions', () => {
        signIn(USER, PASSWORD);
        endAllSessionsOf(USER).its('status').should('eq', 'TERMINATED');
        // Jahia refuses a session that started in the same millisecond as the end of the sessions.
        // eslint-disable-next-line cypress/no-unnecessary-waiting
        cy.wait(1000);
        signIn(USER, PASSWORD).then(again => {
            isSignedIn(again.cookies).should('eq', true);
            sessionsOf(USER).should('have.length', 1);
        });
    });

    it('does not end the sessions of another user', () => {
        signIn(USER, PASSWORD).then(user => {
            signIn(ADMIN, PASSWORD).then(admin => {
                endAllSessionsOf(USER).its('status').should('eq', 'TERMINATED');
                isSignedIn(user.cookies).should('eq', false);
                isSignedIn(admin.cookies).should('eq', true);
            });
        });
    });

    it('answers NOT_FOUND for a session or a user that does not exist', () => {
        terminateSession('a'.repeat(64)).should('deep.include', {status: 'NOT_FOUND', count: 0});
        terminateUserSessions('/users/no/such/user').should('deep.include', {status: 'NOT_FOUND', count: 0});
        // A path that exists, but is not a user.
        terminateUserSessions('/sites/systemsite').should('deep.include', {status: 'NOT_FOUND', count: 0});
        terminateUserSessions('/users/guest').should('deep.include', {status: 'NOT_FOUND', count: 0});
    });

    it('refuses a value that is not a session reference', () => {
        cy.apollo({mutation: TERMINATE_SESSION, variables: {ref: '../../etc/passwd'}, errorPolicy: 'all'}).then(
            (result: unknown) => {
                expect(messagesOf(result)).to.not.be.empty;
                expect(messagesOf(result)).to.not.contain('passwd');
            }
        );
    });
});
