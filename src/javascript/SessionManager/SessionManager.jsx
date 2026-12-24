import React, {useMemo, useState} from 'react';
import PropTypes from 'prop-types';
import {useMutation, useQuery} from '@apollo/client';
import {useTranslation} from 'react-i18next';
import styles from './SessionManager.module.scss';
import {GET_SESSIONS, TERMINATE_SESSION, TERMINATE_USER_SESSIONS} from './SessionManager.gql';
import {ConfirmDialog} from './ConfirmDialog';
import {SessionTable} from './SessionTable';
import {countByUser, errorMessage, filterSessions, resultMessageKey} from './helpers';

const NAMESPACE = 'jahia-session-manager';

/** Always in the page, so that a screen reader announces the result of each action. */
const ResultMessage = ({result}) => {
    const {t} = useTranslation(NAMESPACE);
    if (!result) {
        return <p aria-live="assertive" className={styles.srOnly} role="alert"/>;
    }

    return (
        <p
            aria-live="assertive"
            className={`${styles.result} ${result.isError ? styles.resultError : styles.resultSuccess}`}
            role="alert"
        >
            {result.isError ? t('result.errorPrefix') : t('result.successPrefix')} {result.text}
        </p>
    );
};

ResultMessage.propTypes = {
    result: PropTypes.shape({
        isError: PropTypes.bool.isRequired,
        text: PropTypes.string.isRequired
    })
};

/** The question of the dialog: for one session, or for all the sessions of a user. */
const dialogMessage = (pending, t) => {
    if (!pending) {
        return '';
    }

    const key = pending.type === 'user' ? 'dialog.messageUser' : 'dialog.messageSession';
    return t(key, {user: pending.session.username, address: pending.session.sourceIp});
};

export const SessionManager = () => {
    const {t} = useTranslation(NAMESPACE);
    const [filter, setFilter] = useState('');
    const [pending, setPending] = useState(null);
    const [result, setResult] = useState(null);

    const {data, loading, error, refetch} = useQuery(GET_SESSIONS, {fetchPolicy: 'network-only'});
    const [terminateSession, {loading: endingSession}] = useMutation(TERMINATE_SESSION);
    const [terminateUserSessions, {loading: endingUser}] = useMutation(TERMINATE_USER_SESSIONS);

    const sessions = useMemo(() => data?.sessionManager?.sessions || [], [data]);
    const status = data?.sessionManager?.status;
    const visible = useMemo(() => filterSessions(sessions, filter), [sessions, filter]);
    const userCounts = useMemo(() => countByUser(sessions), [sessions]);
    const isBusy = endingSession || endingUser;

    const confirm = async () => {
        const action = pending;
        setPending(null);
        try {
            const response = action.type === 'user' ?
                await terminateUserSessions({variables: {userKey: action.session.userKey}}) :
                await terminateSession({variables: {ref: action.session.ref}});
            const outcome = response.data?.sessionManager?.[action.type === 'user' ? 'terminateUserSessions' : 'terminateSession'];
            setResult({
                isError: !['TERMINATED', 'REQUESTED'].includes(outcome?.status),
                text: t(resultMessageKey(outcome?.status), {user: action.session.username})
            });
        } catch (error) {
            console.error('Session manager: the request to end sessions failed:', errorMessage(error));
            setResult({isError: true, text: t('result.failed', {user: action.session.username})});
        }

        try {
            await refetch();
        } catch (error) {
            // The query shows its own error. It fails when the action ended the session of this page.
            console.error('Session manager: the session list could not be read again:', errorMessage(error));
        }
    };

    const includesCurrent = pending && (pending.session.current ||
        (pending.type === 'user' && sessions.some(s => s.current && s.userKey === pending.session.userKey)));

    return (
        <main className={styles.page}>
            <h1 className={styles.title}>{t('label.title')}</h1>
            <p className={styles.intro}>{t('label.description')}</p>
            <p className={styles.note}>{t('label.limits')}</p>

            {status && (
                <p className={styles.coverage}>
                    {status.clusterWide ? t('coverage.cluster') : t('coverage.node', {node: status.node})}
                </p>
            )}

            {/* An output element is a status message for a screen reader. Its text starts with the word
                "Warning", so the color is not the only sign. */}
            {status?.truncated && <output className={styles.warning}>{t('coverage.truncated')}</output>}

            <div className={styles.toolbar}>
                <label className={styles.label} htmlFor="sm-filter">{t('filter.label')}</label>
                <input
                    className={styles.input}
                    id="sm-filter"
                    type="search"
                    value={filter}
                    onChange={event => setFilter(event.target.value)}
                />
                <button className={styles.button} disabled={loading} type="button" onClick={() => refetch()}>
                    {t('action.refresh')}
                </button>
            </div>

            {/* Always in the page, so that a screen reader announces each change. */}
            <output aria-live="polite" className={styles.count}>
                {loading ? t('label.loading') : t('label.count', {count: visible.length, total: sessions.length})}
            </output>
            <ResultMessage result={result}/>

            {error && <p className={`${styles.result} ${styles.resultError}`}>{t('label.loadError')}</p>}

            {!loading && !error && visible.length === 0 && <p className={styles.empty}>{t('label.empty')}</p>}

            {visible.length > 0 && (
                <SessionTable
                    isBusy={isBusy}
                    sessions={visible}
                    userCounts={userCounts}
                    onEndSession={session => setPending({type: 'session', session})}
                    onEndUserSessions={session => setPending({type: 'user', session})}
                />
            )}

            <ConfirmDialog
                confirmLabel={pending?.type === 'user' ? t('dialog.confirmUser') : t('dialog.confirmSession')}
                isOpen={Boolean(pending)}
                message={dialogMessage(pending, t)}
                title={t('dialog.title')}
                warning={includesCurrent ? t('dialog.currentWarning') : null}
                onCancel={() => setPending(null)}
                onConfirm={confirm}
            />
        </main>
    );
};

export default SessionManager;
