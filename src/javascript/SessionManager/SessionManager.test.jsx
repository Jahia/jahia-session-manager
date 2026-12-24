import {vi} from 'vitest';
import React from 'react';
import {fireEvent, render, screen, waitFor, within} from '@testing-library/react';
import {SessionManager} from './SessionManager';
import {TERMINATE_SESSION, TERMINATE_USER_SESSIONS} from './SessionManager.gql';

vi.mock('react-i18next', () => ({
    useTranslation: () => ({
        t: (key, options) => (options ? `${key} ${JSON.stringify(options)}` : key),
        i18n: {language: 'en'}
    })
}));

const apollo = vi.hoisted(() => ({useQuery: vi.fn(), useMutation: vi.fn()}));
vi.mock('@apollo/client', () => ({
    gql: strings => strings.join(''),
    useQuery: apollo.useQuery,
    useMutation: apollo.useMutation
}));

const SESSIONS = [
    {ref: 'r1', userKey: '/users/alice', username: 'alice', creationTime: '2026-12-23T08:00:00Z', lastAccessTime: '2026-12-23T10:00:00Z',
        maxInactiveSeconds: 1800, sourceIp: '192.0.2.10', userAgent: 'Mozilla/5.0 (X11; Linux x86_64) Firefox/130.0', node: 'node-a', current: false},
    {ref: 'r2', userKey: '/users/alice', username: 'alice', creationTime: '2026-12-23T08:30:00Z', lastAccessTime: '2026-12-23T09:00:00Z',
        maxInactiveSeconds: 1800, sourceIp: '198.51.100.7', userAgent: 'curl/8.5.0', node: 'node-b', current: false},
    {ref: 'r3', userKey: '/users/root', username: 'root', creationTime: '2026-12-23T09:30:00Z', lastAccessTime: '2026-12-23T10:01:00Z',
        maxInactiveSeconds: 1800, sourceIp: '203.0.113.5', userAgent: 'agent', node: 'node-a', current: true}
];

let refetch;
let terminateSession;
let terminateUserSessions;

const mockQuery = (overrides = {}) => apollo.useQuery.mockReturnValue({
    data: {sessionManager: {status: {node: 'node-a', clusterWide: false, distributedSessions: false, truncated: false}, sessions: SESSIONS}},
    loading: false,
    error: undefined,
    refetch,
    ...overrides
});

beforeEach(() => {
    refetch = vi.fn().mockResolvedValue({});
    terminateSession = vi.fn().mockResolvedValue({data: {sessionManager: {terminateSession: {status: 'TERMINATED', count: 1}}}});
    terminateUserSessions = vi.fn().mockResolvedValue({data: {sessionManager: {terminateUserSessions: {status: 'TERMINATED', count: 2}}}});
    apollo.useMutation.mockImplementation(mutation => {
        if (mutation === TERMINATE_SESSION) {
            return [terminateSession, {loading: false}];
        }

        return mutation === TERMINATE_USER_SESSIONS ? [terminateUserSessions, {loading: false}] : [vi.fn(), {loading: false}];
    });
    mockQuery();
});

afterEach(() => {
    vi.restoreAllMocks();
});

const rowOf = address => screen.getByText(address).closest('tr');

describe('SessionManager', () => {
    test('lists the sessions with their user, address, browser and node', () => {
        render(<SessionManager/>);
        expect(screen.getAllByRole('row')).toHaveLength(4);
        const row = rowOf('192.0.2.10');
        expect(within(row).getByRole('rowheader')).toHaveTextContent('alice');
        expect(within(row).getByText('Firefox 130 / Linux')).toBeInTheDocument();
        expect(within(row).getByText('node-a')).toBeInTheDocument();
    });

    test('never asks the server for a session ID', () => {
        render(<SessionManager/>);
        expect(String(apollo.useQuery.mock.calls[0][0])).not.toMatch(/sessionId|\bid\b/);
    });

    test('marks the session of the administrator', () => {
        render(<SessionManager/>);
        expect(within(rowOf('203.0.113.5')).getByText('table.currentSession')).toBeInTheDocument();
        expect(within(rowOf('192.0.2.10')).queryByText('table.currentSession')).not.toBeInTheDocument();
    });

    test('says what the list covers on a standalone server and on a cluster', () => {
        const {unmount} = render(<SessionManager/>);
        expect(screen.getByText(/coverage\.node/)).toHaveTextContent('node-a');
        unmount();
        mockQuery({data: {sessionManager: {status: {node: 'node-a', clusterWide: true, distributedSessions: true}, sessions: []}}});
        render(<SessionManager/>);
        expect(screen.getByText('coverage.cluster')).toBeInTheDocument();
    });

    test('warns in a status message when the server reached the limit of its list', () => {
        mockQuery({data: {sessionManager: {status: {node: 'node-a', clusterWide: false, distributedSessions: false, truncated: true}, sessions: SESSIONS}}});
        render(<SessionManager/>);
        const warning = screen.getByText('coverage.truncated');
        expect(screen.getAllByRole('status')).toContain(warning);
    });

    test('shows no warning when the list is complete', () => {
        render(<SessionManager/>);
        expect(screen.queryByText('coverage.truncated')).not.toBeInTheDocument();
    });

    test('filters the sessions and announces the count', () => {
        render(<SessionManager/>);
        fireEvent.change(screen.getByLabelText('filter.label'), {target: {value: '198.51'}});
        expect(screen.getAllByRole('row')).toHaveLength(2);
        expect(screen.getByRole('status')).toHaveTextContent('"count":1,"total":3');
    });

    test('shows a message when no session matches', () => {
        render(<SessionManager/>);
        fireEvent.change(screen.getByLabelText('filter.label'), {target: {value: 'nobody'}});
        expect(screen.getByText('label.empty')).toBeInTheDocument();
        expect(screen.queryByRole('table')).not.toBeInTheDocument();
    });

    test('shows the loading state and a load error', () => {
        mockQuery({data: undefined, loading: true});
        const {unmount} = render(<SessionManager/>);
        expect(screen.getByRole('status')).toHaveTextContent('label.loading');
        unmount();
        mockQuery({data: undefined, error: new Error('403')});
        render(<SessionManager/>);
        expect(screen.getByText('label.loadError')).toBeInTheDocument();
    });

    test('ends one session only after a confirmation, then reloads the list', async () => {
        render(<SessionManager/>);
        fireEvent.click(within(rowOf('192.0.2.10')).getByText('action.endSession'));
        expect(terminateSession).not.toHaveBeenCalled();
        expect(screen.getByRole('alertdialog')).toHaveTextContent('dialog.messageSession');

        fireEvent.click(screen.getByText('dialog.confirmSession'));

        await waitFor(() => expect(refetch).toHaveBeenCalled());
        expect(terminateSession).toHaveBeenCalledWith({variables: {ref: 'r1'}});
        expect(screen.getByRole('alert')).toHaveTextContent('result.successPrefix result.terminated');
    });

    test('does nothing when the administrator cancels', () => {
        render(<SessionManager/>);
        fireEvent.click(within(rowOf('192.0.2.10')).getByText('action.endSession'));
        fireEvent.click(screen.getByText('dialog.cancel'));
        expect(terminateSession).not.toHaveBeenCalled();
        expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
    });

    test('ends all the sessions of a user with the user key', async () => {
        render(<SessionManager/>);
        const button = within(rowOf('192.0.2.10')).getByRole('button', {name: /action\.endAllSessionsOf/});
        expect(button).toHaveTextContent('"count":2');
        fireEvent.click(button);
        fireEvent.click(screen.getByText('dialog.confirmUser'));

        await waitFor(() => expect(terminateUserSessions).toHaveBeenCalledWith({variables: {userKey: '/users/alice'}}));
        expect(terminateSession).not.toHaveBeenCalled();
    });

    test('warns before the administrator ends their own session', () => {
        render(<SessionManager/>);
        fireEvent.click(within(rowOf('192.0.2.10')).getByText('action.endSession'));
        expect(screen.queryByText('dialog.currentWarning')).not.toBeInTheDocument();
        fireEvent.click(screen.getByText('dialog.cancel'));

        fireEvent.click(within(rowOf('203.0.113.5')).getByRole('button', {name: /action\.endAllSessionsOf/}));
        expect(screen.getByText('dialog.currentWarning')).toBeInTheDocument();
    });

    test('reports a session that the server could not end as an error', async () => {
        terminateSession.mockResolvedValue({data: {sessionManager: {terminateSession: {status: 'FAILED', count: 1}}}});
        render(<SessionManager/>);
        fireEvent.click(within(rowOf('192.0.2.10')).getByText('action.endSession'));
        fireEvent.click(screen.getByText('dialog.confirmSession'));

        await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('result.errorPrefix result.failed'));
    });

    test('reports a request that the server refused as an error', async () => {
        const consoleError = vi.spyOn(console, 'error').mockImplementation(() => {});
        terminateSession.mockRejectedValue(new Error('Permission denied'));
        render(<SessionManager/>);
        fireEvent.click(within(rowOf('192.0.2.10')).getByText('action.endSession'));
        fireEvent.click(screen.getByText('dialog.confirmSession'));

        await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('result.errorPrefix result.failed'));
        expect(refetch).toHaveBeenCalled();
        expect(consoleError).toHaveBeenCalledTimes(1);
        expect(consoleError).toHaveBeenCalledWith(expect.any(String), 'Permission denied');
    });

    test('reports a partial end of the sessions of a user as an error', async () => {
        terminateUserSessions.mockResolvedValue({data: {sessionManager: {terminateUserSessions: {status: 'PARTIAL', count: 2}}}});
        render(<SessionManager/>);
        fireEvent.click(within(rowOf('192.0.2.10')).getByRole('button', {name: /action\.endAllSessionsOf/}));
        fireEvent.click(screen.getByText('dialog.confirmUser'));

        await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('result.errorPrefix result.partial'));
    });

    test('reports a refusal to end a session of root as an error', async () => {
        terminateSession.mockResolvedValue({data: {sessionManager: {terminateSession: {status: 'FORBIDDEN', count: 0}}}});
        render(<SessionManager/>);
        fireEvent.click(within(rowOf('203.0.113.5')).getByText('action.endSession'));
        fireEvent.click(screen.getByText('dialog.confirmSession'));

        await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('result.errorPrefix result.forbidden'));
    });

    test('keeps the result when the list cannot be read again', async () => {
        const consoleError = vi.spyOn(console, 'error').mockImplementation(() => {});
        refetch.mockRejectedValue(new Error('401'));
        render(<SessionManager/>);
        fireEvent.click(within(rowOf('203.0.113.5')).getByText('action.endSession'));
        fireEvent.click(screen.getByText('dialog.confirmSession'));

        await waitFor(() => expect(consoleError).toHaveBeenCalledWith(expect.any(String), '401'));
        expect(consoleError).toHaveBeenCalledTimes(1);
        expect(screen.getByRole('alert')).toHaveTextContent('result.successPrefix result.terminated');
    });

    test('says that a session of another node was requested', async () => {
        terminateSession.mockResolvedValue({data: {sessionManager: {terminateSession: {status: 'REQUESTED', count: 1}}}});
        render(<SessionManager/>);
        fireEvent.click(within(rowOf('198.51.100.7')).getByText('action.endSession'));
        fireEvent.click(screen.getByText('dialog.confirmSession'));

        await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('result.successPrefix result.requested'));
    });

    test('reloads the list with the Refresh button', () => {
        render(<SessionManager/>);
        fireEvent.click(screen.getByText('action.refresh'));
        expect(refetch).toHaveBeenCalledTimes(1);
    });
});
