import {createUser, deleteUser, grantRoles} from '@jahia/cypress';
import {
    ADMIN_PATH,
    endSessionsOfUsers,
    isSignedIn,
    newPassword,
    ROLE_NAME,
    signIn
} from '../support/sessionManager';

/**
 * The administration page, in a browser.
 *
 * A test of the GraphQL API does not prove what the page shows, so these tests load the page.
 */
describe('Session manager: administration page', () => {
    const ADMIN = 'smPageAdmin';
    const DENIED = 'smPageDenied';
    const USER = 'smPageUser';
    const PASSWORD = newPassword();
    const USERS = [ADMIN, DENIED, USER];
    const DEVICE = 'Mozilla/5.0 (X11; Linux x86_64; rv:130.0) Gecko/20100101 Firefox/130.0';

    const rowOf = (text: string) => cy.contains('tbody tr', text);

    before(() => {
        // A run that stopped early leaves its users, with a password that this run does not know.
        endSessionsOfUsers(USERS);
        USERS.forEach(name => deleteUser(name));
        USERS.forEach(name => createUser(name, PASSWORD));
        grantRoles('/', [ROLE_NAME], ADMIN, 'USER');
    });

    // A license limits the number of signed-in users: each test ends the sessions that it opens,
    // the browser session of the administrator included.
    afterEach(() => {
        endSessionsOfUsers(USERS);
    });

    after(() => {
        cy.apolloClient();
        USERS.forEach(name => deleteUser(name));
    });

    it('shows the sessions, and marks the session of the administrator', () => {
        signIn(USER, PASSWORD, {userAgent: DEVICE});
        cy.login(ADMIN, PASSWORD);
        cy.visit(ADMIN_PATH);

        cy.contains('h1', 'Sessions').should('be.visible');
        cy.contains('table caption', 'Sessions of the signed-in users').should('exist');
        rowOf(USER).within(() => {
            cy.contains('Firefox 130 / Linux').should('be.visible');
            cy.contains('your session').should('not.exist');
        });
        // The browser of this test is the session of the administrator.
        cy.contains('tbody tr', 'your session').should('contain.text', ADMIN);
    });

    it('has an entry in the administration menu', () => {
        cy.login(ADMIN, PASSWORD);
        cy.visit(ADMIN_PATH);
        cy.contains('h1', 'Sessions').should('be.visible');
        cy.get('[role="treeitem"]').contains('Sessions').should('exist');
    });

    it('filters the list', () => {
        signIn(USER, PASSWORD, {userAgent: DEVICE});
        cy.login(ADMIN, PASSWORD);
        cy.visit(ADMIN_PATH);
        rowOf(USER).should('exist');

        cy.get('#sm-filter').type('no-such-user');
        cy.contains('No session matches.').should('be.visible');
        cy.get('table').should('not.exist');

        cy.get('#sm-filter').clear();
        cy.get('#sm-filter').type(USER);
        cy.get('tbody tr').should('have.length', 1);
        cy.contains('[role="status"]', '1 session shown').should('exist');
    });

    it('ends a session only after a confirmation', () => {
        signIn(USER, PASSWORD, {userAgent: DEVICE}).then(user => {
            cy.login(ADMIN, PASSWORD);
            cy.visit(ADMIN_PATH);

            // Cancel: nothing happens.
            rowOf(USER).contains('button', 'End session').click();
            cy.get('[role="alertdialog"]').should('be.visible').and('contain.text', USER);
            cy.focused().should('have.text', 'Cancel');
            cy.contains('[role="alertdialog"] button', 'Cancel').click();
            cy.get('[role="alertdialog"]').should('not.exist');
            isSignedIn(user.cookies).should('eq', true);

            // Confirm: the session ends, and the page says so.
            rowOf(USER).contains('button', 'End session').click();
            cy.contains('[role="alertdialog"] button', 'End session').click();
            cy.contains('[role="alert"]', 'Done:').should('be.visible');
            cy.contains('tbody tr', USER).should('not.exist');
            isSignedIn(user.cookies).should('eq', false);
        });
    });

    it('ends all the sessions of a user', () => {
        signIn(USER, PASSWORD, {userAgent: DEVICE}).then(first => {
            signIn(USER, PASSWORD, {userAgent: 'curl/8.5.0', rememberMe: true}).then(second => {
                cy.login(ADMIN, PASSWORD);
                cy.visit(ADMIN_PATH);
                cy.get('#sm-filter').type(USER);
                cy.get('tbody tr').should('have.length', 2);

                cy.get('tbody tr').first().contains('button', 'End all sessions of the user (2)').click();
                cy.get('[role="alertdialog"]').should('contain.text', 'remember me');
                cy.contains('[role="alertdialog"] button', 'End all sessions').click();
                cy.contains('[role="alert"]', 'Done:').should('be.visible');
                cy.contains('No session matches.').should('be.visible');
                isSignedIn(first.cookies).should('eq', false);
                isSignedIn(second.cookies).should('eq', false);
            });
        });
    });

    it('warns before the administrator ends their own session', () => {
        cy.login(ADMIN, PASSWORD);
        cy.visit(ADMIN_PATH);
        cy.contains('tbody tr', 'your session').contains('button', 'End session').click();
        cy.get('[role="alertdialog"]').should('contain.text', 'this ends your own session');
        cy.get('body').type('{esc}');
        cy.get('[role="alertdialog"]').should('not.exist');
    });

    it('does not show the page to a user without the permission', () => {
        cy.login(DENIED, PASSWORD);
        cy.visit(ADMIN_PATH, {failOnStatusCode: false});
        // The test above loads the same address and finds this title: only the permission differs.
        cy.contains('h1', 'Sessions').should('not.exist');
        cy.get('#sm-filter').should('not.exist');
    });
});
