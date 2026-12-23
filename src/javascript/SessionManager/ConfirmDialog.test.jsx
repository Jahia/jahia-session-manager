import {vi} from 'vitest';
import React from 'react';
import {fireEvent, render, screen} from '@testing-library/react';
import {ConfirmDialog} from './ConfirmDialog';

vi.mock('react-i18next', () => ({
    useTranslation: () => ({t: key => key})
}));

const renderDialog = (props = {}) => {
    const onConfirm = vi.fn();
    const onCancel = vi.fn();
    render(
        <ConfirmDialog
            isOpen
            confirmLabel="End session"
            message="End the session of alice?"
            title="Confirm"
            onCancel={onCancel}
            onConfirm={onConfirm}
            {...props}
        />
    );
    return {onConfirm, onCancel};
};

describe('ConfirmDialog', () => {
    test('renders nothing when it is closed', () => {
        renderDialog({isOpen: false});
        expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
    });

    test('is a modal dialog named by its title and described by its message', () => {
        renderDialog();
        const dialog = screen.getByRole('alertdialog');
        expect(dialog).toHaveAttribute('aria-modal', 'true');
        expect(dialog).toHaveAccessibleName('Confirm');
        expect(dialog).toHaveAccessibleDescription('End the session of alice?');
    });

    test('puts the focus on Cancel, the safe choice, when it opens', () => {
        renderDialog();
        expect(screen.getByText('dialog.cancel')).toHaveFocus();
    });

    test('keeps the focus in the dialog with Tab', () => {
        renderDialog();
        const dialog = screen.getByRole('alertdialog');
        fireEvent.keyDown(dialog, {key: 'Tab'});
        expect(screen.getByText('End session')).toHaveFocus();
        fireEvent.keyDown(dialog, {key: 'Tab', shiftKey: true});
        expect(screen.getByText('dialog.cancel')).toHaveFocus();
    });

    test('cancels with Escape and with the Cancel button', () => {
        const {onCancel, onConfirm} = renderDialog();
        fireEvent.keyDown(screen.getByRole('alertdialog'), {key: 'Escape'});
        fireEvent.click(screen.getByText('dialog.cancel'));
        expect(onCancel).toHaveBeenCalledTimes(2);
        expect(onConfirm).not.toHaveBeenCalled();
    });

    test('confirms with the confirm button', () => {
        const {onConfirm} = renderDialog();
        fireEvent.click(screen.getByText('End session'));
        expect(onConfirm).toHaveBeenCalledTimes(1);
    });

    test('shows the warning in the description of the dialog', () => {
        renderDialog({warning: 'This ends your own session.'});
        expect(screen.getByRole('alertdialog')).toHaveAccessibleDescription(/This ends your own session\./);
    });

    test('gives the focus back to the button that opened it', () => {
        const Opener = () => {
            const [open, setOpen] = React.useState(false);
            return (
                <>
                    <button type="button" onClick={() => setOpen(true)}>open</button>
                    <ConfirmDialog
                        confirmLabel="ok"
                        isOpen={open}
                        message="m"
                        title="t"
                        onCancel={() => setOpen(false)}
                        onConfirm={() => setOpen(false)}
                    />
                </>
            );
        };

        render(<Opener/>);
        const opener = screen.getByText('open');
        opener.focus();
        fireEvent.click(opener);
        fireEvent.click(screen.getByText('dialog.cancel'));
        expect(opener).toHaveFocus();
    });
});
