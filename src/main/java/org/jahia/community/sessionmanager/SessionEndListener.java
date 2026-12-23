package org.jahia.community.sessionmanager;

import org.jahia.bin.listeners.HttpListener;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import javax.servlet.http.HttpSessionEvent;

/** Removes a session from the list when it ends: a logout, a timeout, or a new login. */
@Component(service = HttpListener.class, immediate = true)
public class SessionEndListener implements HttpListener {

    private SessionManagerService service;

    @Reference
    public void setService(SessionManagerService service) {
        this.service = service;
    }

    @Override
    public void sessionDestroyed(HttpSessionEvent event) {
        if (event != null && event.getSession() != null) {
            service.getManager().sessionEnded(event.getSession().getId());
        }
    }
}
