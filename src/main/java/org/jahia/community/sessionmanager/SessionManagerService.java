package org.jahia.community.sessionmanager;

import org.jahia.community.sessionmanager.audit.AuditPublisher;
import org.jahia.community.sessionmanager.cluster.ClusterChannelTracker;
import org.jahia.community.sessionmanager.core.JcrUserSessionInvalidator;
import org.jahia.community.sessionmanager.core.LocalSessionRegistry;
import org.jahia.community.sessionmanager.core.SessionEnder;
import org.jahia.community.sessionmanager.core.SessionManager;
import org.jahia.settings.SettingsBean;
import org.osgi.framework.BundleContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.component.annotations.ReferenceCardinality;
import org.osgi.service.component.annotations.ReferencePolicy;
import org.osgi.service.event.EventAdmin;
import org.osgi.util.tracker.ServiceTracker;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Builds the {@link SessionManager} of this node, and gives it to the servlet filter, the session
 * listener and the GraphQL API.
 */
@Component(service = SessionManagerService.class, immediate = true)
public class SessionManagerService {

    static final String DISTRIBUTED_SESSIONS_SERVICE = "org.jahia.modules.session.api.DistributedSessionsService";
    static final String STANDALONE_NODE = "standalone";

    private final AtomicReference<EventAdmin> eventAdmin = new AtomicReference<>();
    private final AtomicReference<SessionManager> manager = new AtomicReference<>();
    private ServiceTracker<Object, Object> distributedSessions;
    private ClusterChannelTracker cluster;

    @Reference(cardinality = ReferenceCardinality.OPTIONAL, policy = ReferencePolicy.DYNAMIC, unbind = "unsetEventAdmin")
    public void setEventAdmin(EventAdmin eventAdmin) {
        this.eventAdmin.set(eventAdmin);
    }

    public void unsetEventAdmin(EventAdmin removed) {
        // A new service can be bound before the old one is unbound: clear the old one only.
        eventAdmin.compareAndSet(removed, null);
    }

    @Activate
    public void activate(BundleContext bundleContext) {
        String node = nodeName();
        // Tracked by name: the package of distributed-sessions exists only when that module is started.
        distributedSessions = new ServiceTracker<>(bundleContext, DISTRIBUTED_SESSIONS_SERVICE, null);
        distributedSessions.open();
        cluster = new ClusterChannelTracker(message -> manager.get().onClusterMessage(message));
        manager.set(new SessionManager(new LocalSessionRegistry(node),
                new SessionEnder(distributedSessions::getService), cluster::get, new JcrUserSessionInvalidator(),
                new AuditPublisher(eventAdmin::get), System::currentTimeMillis, node));
        cluster.open(bundleContext);
    }

    @Deactivate
    public void deactivate() {
        cluster.close();
        distributedSessions.close();
    }

    public SessionManager getManager() {
        return manager.get();
    }

    private static String nodeName() {
        SettingsBean settings = SettingsBean.getInstance();
        String serverId = System.getProperty("cluster.node.serverId");
        return settings != null && settings.isClusterActivated() && serverId != null ? serverId : STANDALONE_NODE;
    }
}
