package org.jahia.community.sessionmanager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.jahia.bin.listeners.HttpListener;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import javax.servlet.http.HttpSessionEvent;

/** Removes a session from the list when it ends: a logout, a timeout, or a new login. */
@Component(service = HttpListener.class, immediate = true)
public class SessionEndListener implements HttpListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(SessionEndListener.class);

    private SessionManagerService service;

    @Reference
    public void setService(SessionManagerService service) {
        this.service = service;
    }

    @Override
    public void sessionDestroyed(HttpSessionEvent event) {
        try {
            if (event != null && event.getSession() != null) {
                service.getManager().sessionEnded(event.getSession().getId());
            }
        } catch (RuntimeException | LinkageError e) {
            // The message can carry the session ID: log the class only.
            LOGGER.warn("Cannot remove an ended session from the session list: {}", e.getClass().getName());
        }
    }
}
