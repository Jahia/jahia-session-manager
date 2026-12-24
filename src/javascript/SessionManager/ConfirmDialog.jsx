import React, {useEffect, useRef} from 'react';
import PropTypes from 'prop-types';
import {useTranslation} from 'react-i18next';
import styles from './SessionManager.module.scss';

/**
 * A modal dialog that asks for a confirmation before an action that cannot be undone.
 * The focus goes to "Cancel" when it opens, stays in the dialog, and goes back to the button that
 * opened it. Escape cancels.
 */
export const ConfirmDialog = ({isOpen, title, message, warning, confirmLabel, onConfirm, onCancel}) => {
    const {t} = useTranslation('jahia-session-manager');
    const cancelRef = useRef(null);
    const confirmRef = useRef(null);

    useEffect(() => {
        if (!isOpen) {
            return undefined;
        }

        const opener = document.activeElement;
        cancelRef.current?.focus();
        return () => {
            if (opener && typeof opener.focus === 'function') {
                opener.focus();
            }
        };
    }, [isOpen]);

    // The dialog is modal: it handles the keyboard of the whole page while it is open.
    useEffect(() => {
        if (!isOpen) {
            return undefined;
        }

        const handleKeyDown = event => {
            if (event.key === 'Escape') {
                event.preventDefault();
                onCancel();
                return;
            }

            if (event.key !== 'Tab') {
                return;
            }

            // Two buttons only: Tab and Shift+Tab both go to the other one.
            event.preventDefault();
            const next = document.activeElement === cancelRef.current ? confirmRef.current : cancelRef.current;
            next?.focus();
        };

        document.addEventListener('keydown', handleKeyDown);
        return () => document.removeEventListener('keydown', handleKeyDown);
    }, [isOpen, onCancel]);

    if (!isOpen) {
        return null;
    }

    return (
        <div className={styles.backdrop}>
            <div
                aria-describedby="sm-dialog-message"
                aria-labelledby="sm-dialog-title"
                aria-modal="true"
                className={styles.dialog}
                role="alertdialog"
            >
                <h2 className={styles.dialogTitle} id="sm-dialog-title">{title}</h2>
                <div id="sm-dialog-message">
                    <p className={styles.dialogMessage}>{message}</p>
                    {warning && <p className={styles.dialogWarning}>{warning}</p>}
                </div>
                <div className={styles.dialogActions}>
                    <button ref={cancelRef} className={styles.button} type="button" onClick={onCancel}>
                        {t('dialog.cancel')}
                    </button>
                    <button
                        ref={confirmRef}
                        className={`${styles.button} ${styles.buttonDanger}`}
                        type="button"
                        onClick={onConfirm}
                    >
                        {confirmLabel}
                    </button>
                </div>
            </div>
        </div>
    );
};

ConfirmDialog.propTypes = {
    isOpen: PropTypes.bool.isRequired,
    title: PropTypes.string.isRequired,
    message: PropTypes.string.isRequired,
    warning: PropTypes.string,
    confirmLabel: PropTypes.string.isRequired,
    onConfirm: PropTypes.func.isRequired,
    onCancel: PropTypes.func.isRequired
};

export default ConfirmDialog;
