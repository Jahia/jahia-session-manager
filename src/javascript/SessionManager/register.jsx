import React from 'react';
import {registry} from '@jahia/ui-extender';
import {SessionManager} from './SessionManager';

export default function register() {
    registry.add('adminRoute', 'sessionManager', {
        targets: ['administration-server-usersAndRoles:99'],
        requiredPermission: 'sessionManagerAdmin',
        label: 'jahia-session-manager:label.menuEntry',
        isSelectable: true,
        render: () => <SessionManager/>
    });
}
