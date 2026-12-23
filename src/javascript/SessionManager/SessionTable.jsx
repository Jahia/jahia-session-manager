import React from 'react';
import PropTypes from 'prop-types';
import {useTranslation} from 'react-i18next';
import styles from './SessionManager.module.scss';
import {formatDateTime, summarizeUserAgent} from './helpers';

/** The table of the sessions, with the two actions of each row. */
export const SessionTable = ({sessions, userCounts, isBusy, onEndSession, onEndUserSessions}) => {
    const {t, i18n} = useTranslation('jahia-session-manager');

    return (
        <div className={styles.tableScroll}>
            <table className={styles.table}>
                <caption className={styles.srOnly}>{t('table.caption')}</caption>
                <thead>
                    <tr>
                        <th scope="col">{t('table.user')}</th>
                        <th scope="col">{t('table.started')}</th>
                        <th aria-sort="descending" scope="col">{t('table.lastActivity')}</th>
                        <th scope="col">{t('table.address')}</th>
                        <th scope="col">{t('table.client')}</th>
                        <th scope="col">{t('table.node')}</th>
                        <th scope="col">{t('table.actions')}</th>
                    </tr>
                </thead>
                <tbody>
                    {sessions.map(session => (
                        <tr key={session.ref}>
                            <th scope="row">
                                {session.username}
                                {session.current && <span className={styles.badge}>{t('table.currentSession')}</span>}
                            </th>
                            <td>{formatDateTime(session.creationTime, i18n.language)}</td>
                            <td>{formatDateTime(session.lastAccessTime, i18n.language)}</td>
                            <td className={styles.mono}>{session.sourceIp}</td>
                            <td>
                                {summarizeUserAgent(session.userAgent)}
                                <span className={styles.detail}>{session.userAgent}</span>
                            </td>
                            <td>{session.node}</td>
                            <td>
                                <div className={styles.rowActions}>
                                    <button
                                        aria-label={t('action.endSessionOf', {user: session.username, address: session.sourceIp})}
                                        className={styles.button}
                                        disabled={isBusy}
                                        type="button"
                                        onClick={() => onEndSession(session)}
                                    >
                                        {t('action.endSession')}
                                    </button>
                                    <button
                                        aria-label={t('action.endAllSessionsOf', {user: session.username})}
                                        className={`${styles.button} ${styles.buttonDanger}`}
                                        disabled={isBusy}
                                        type="button"
                                        onClick={() => onEndUserSessions(session)}
                                    >
                                        {t('action.endAllSessions', {count: userCounts[session.userKey] || 1})}
                                    </button>
                                </div>
                            </td>
                        </tr>
                    ))}
                </tbody>
            </table>
        </div>
    );
};

SessionTable.propTypes = {
    sessions: PropTypes.arrayOf(PropTypes.shape({
        ref: PropTypes.string.isRequired,
        userKey: PropTypes.string.isRequired,
        username: PropTypes.string.isRequired,
        creationTime: PropTypes.string.isRequired,
        lastAccessTime: PropTypes.string.isRequired,
        sourceIp: PropTypes.string.isRequired,
        userAgent: PropTypes.string.isRequired,
        node: PropTypes.string.isRequired,
        current: PropTypes.bool.isRequired
    })).isRequired,
    userCounts: PropTypes.objectOf(PropTypes.number).isRequired,
    isBusy: PropTypes.bool.isRequired,
    onEndSession: PropTypes.func.isRequired,
    onEndUserSessions: PropTypes.func.isRequired
};

export default SessionTable;
