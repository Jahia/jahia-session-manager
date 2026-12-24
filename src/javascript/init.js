import {registry} from '@jahia/ui-extender';
import i18next from 'i18next';
import register from './SessionManager/register';

export default function init() {
    registry.add('callback', 'jahia-session-manager', {
        targets: ['jahiaApp-init:50'],
        callback: async () => {
            await i18next.loadNamespaces('jahia-session-manager');
            register();
        }
    });
}
