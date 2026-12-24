import {createUser, deleteUser, grantRoles} from '@jahia/cypress';
import {
    endSessionsOfUsers,
    errorsOf,
    isSignedIn,
    messagesOf,
    newPassword,
    ROLE_NAME,
    SESSIONS,
    sessionsOf,
    signIn,
    userKeyOf,
    TERMINATE_SESSION,
    TERMINATE_USER_SESSIONS
} from '../support/sessionManager';

/**
 * Who can use the API of the module.
 *
 * The permission `sessionManagerAdmin` gates every field. The module ships the role
 * `session-manager-administrator`, which gives it. No other role gives it: a server administrator
 * who is not `root` needs the role too.
 */
describe('Session manager: permissions', () => {
    const ALLOWED = 'smAllowed';
    const DENIED = 'smDenied';
    const SERVER_ADMIN = 'smServerAdmin';
    const VICTIM = 'smVictim';
    const PASSWORD = newPassword();
    const USERS = [ALLOWED, DENIED, SERVER_ADMIN, VICTIM];

    const expectDenied = (result: unknown) => {
        expect(errorsOf(result), 'denial errors').to.have.length.greaterThan(0);
        expect(messagesOf(result)).to.contain('Permission denied');
    };

    before(() => {
        // A run that stopped early leaves its users, with a password that this run does not know.
        endSessionsOfUsers(USERS);
        USERS.forEach(name => deleteUser(name));
        USERS.forEach(name => createUser(name, PASSWORD));
        grantRoles('/', [ROLE_NAME], ALLOWED, 'USER');
        grantRoles('/', ['server-administrator'], SERVER_ADMIN, 'USER');
    });

    // A license limits the number of signed-in users: each test ends the sessions that it opens.
    afterEach(() => {
        endSessionsOfUsers(USERS);
    });

    after(() => {
        cy.apolloClient();
        USERS.forEach(name => deleteUser(name));
    });

    describe('GraphQL API', () => {
        it('lists the sessions for a user who has only the role of the module', () => {
            cy.apolloClient({username: ALLOWED, password: PASSWORD});
            cy.apollo({query: SESSIONS, fetchPolicy: 'no-cache', errorPolicy: 'all'}).then((result: unknown) => {
                expect(errorsOf(result), 'errors').to.have.length(0);
                const data = (result as { data: { sessionManager: { status: { node: string } } } }).data;
                expect(data.sessionManager.status.node).to.not.be.empty;
            });
        });

        it('refuses the list to a user without the permission', () => {
            cy.apolloClient({username: DENIED, password: PASSWORD});
            cy.apollo({query: SESSIONS, fetchPolicy: 'no-cache', errorPolicy: 'all'}).then(expectDenied);
        });

        it('refuses both actions to a user without the permission, and ends no session', () => {
            signIn(VICTIM, PASSWORD).then(victim => {
                cy.apolloClient({username: ALLOWED, password: PASSWORD});
                sessionsOf(VICTIM).then(sessions => {
                    expect(sessions).to.have.length(1);
                    const [session] = sessions;
                    cy.apolloClient({username: DENIED, password: PASSWORD});
                    cy.apollo({
                        mutation: TERMINATE_SESSION,
                        variables: {ref: session.ref},
                        errorPolicy: 'all'
                    }).then(expectDenied);
                    cy.apollo({
                        mutation: TERMINATE_USER_SESSIONS,
                        variables: {userKey: session.userKey},
                        errorPolicy: 'all'
                    }).then(expectDenied);
                });
                isSignedIn(victim.cookies).should('eq', true);
            });
        });

        // A server administrator has the permission `admin`, and not the permission of the module.
        // The module therefore refuses this user until a person gives the role of the module.
        it('refuses a server administrator who is not root and does not have the role', () => {
            cy.apolloClient({username: SERVER_ADMIN, password: PASSWORD});
            cy.apollo({query: SESSIONS, fetchPolicy: 'no-cache', errorPolicy: 'all'}).then(expectDenied);
        });

        it('refuses the guest user', () => {
            cy.task<{ status: number; body: string }>('rawGraphql', {
                query: '{ sessionManager { sessions { ref } } }',
                origin: Cypress.config('baseUrl')
            }).then(response => {
                expect(response.body).to.not.contain('"ref"');
                expect(response.body).to.contain('Permission denied');
            });
        });
    });

    /**
     * A page of another site can make the browser of an administrator send a request with the
     * cookie of the administrator. Jahia must refuse it: the module has no check of its own.
     */
    describe('Cross-site requests with the cookie of an administrator', () => {
        interface RequestOptions {
            origin?: string;
            contentType?: string;
        }

        const mutationFor = (userKey: string) =>
            `mutation { sessionManager { terminateUserSessions(userKey: "${userKey}") { status count } } }`;

        /**
         * Signs the administrator in, then posts the mutation that ends the sessions of the
         * victim, with the cookies of the administrator and the given headers. Yields the body.
         */
        const postAsAdministrator = (options: RequestOptions): Cypress.Chainable<string> =>
            signIn(ALLOWED, PASSWORD).then(admin => {
                cy.apolloClient({username: ALLOWED, password: PASSWORD});
                return userKeyOf(VICTIM).then(userKey =>
                    cy
                        .task<{status: number; body: string}>('rawGraphql', {
                            query: mutationFor(userKey),
                            cookies: admin.cookies,
                            ...options
                        })
                        .its('body')
                );
            });

        const crossSiteCases = [
            {name: 'a foreign origin and JSON', origin: 'https://attacker.example', contentType: 'application/json'},
            {name: 'a foreign origin and plain text', origin: 'https://attacker.example', contentType: 'text/plain'},
            {name: 'the origin "null" of a sandboxed page', origin: 'null', contentType: 'text/plain'},
            {name: 'no origin and plain text', origin: undefined, contentType: 'text/plain'}
        ];

        for (const {name, origin, contentType} of crossSiteCases) {
            it(`does not end a session for a request with ${name}`, () => {
                signIn(VICTIM, PASSWORD).then(victim => {
                    postAsAdministrator({origin, contentType}).should('not.contain', 'TERMINATED');
                    isSignedIn(victim.cookies).should('eq', true);
                });
            });
        }

        // The control of the tests above: the same request from the site itself ends the sessions.
        it('ends the sessions for the same request from the site itself', () => {
            signIn(VICTIM, PASSWORD).then(victim => {
                postAsAdministrator({origin: Cypress.config('baseUrl')}).should('contain', 'TERMINATED');
                isSignedIn(victim.cookies).should('eq', false);
            });
        });
    });
});
