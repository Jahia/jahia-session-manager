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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Builds the {@link SessionManager} of this node, and gives it to the servlet filter, the session
 * listener and the GraphQL API.
 */
@Component(service = SessionManagerService.class, immediate = true)
public class SessionManagerService {

    static final String DISTRIBUTED_SESSIONS_SERVICE = "org.jahia.modules.session.api.DistributedSessionsService";
    static final String STANDALONE_NODE = "standalone";
    /** The system property that holds the identifier of a cluster node. Jahia sets it at startup. */
    static final String SERVER_ID_PROPERTY = "cluster.node.serverId";
    /** The start of the name of a cluster node that has no identifier. */
    static final String GENERATED_NODE_PREFIX = "unnamed-";
    /** The number of random hexadecimal characters of a generated name: 32 bits, short enough to read. */
    static final int GENERATED_SUFFIX_LENGTH = 8;
    static final String MISSING_SERVER_ID_WARNING = "Cluster mode is active and the property " + SERVER_ID_PROPERTY
            + " has no value: this node uses the generated name {} in the session list and in the security events,"
            + " until the module starts again. Set a unique " + SERVER_ID_PROPERTY
            + " in jahia.node.properties on each cluster node";

    private static final Logger LOGGER = LoggerFactory.getLogger(SessionManagerService.class);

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

    /** The name of this node. Called once for each activation, so a missing identifier gives one warning. */
    private static String nodeName() {
        SettingsBean settings = SettingsBean.getInstance();
        return nodeName(settings != null && settings.isClusterActivated(), System.getProperty(SERVER_ID_PROPERTY),
                SessionManagerService::generatedNodeName, name -> LOGGER.warn(MISSING_SERVER_ID_WARNING, name));
    }

    /**
     * The name of a node. Each node of a cluster needs a name of its own: a node takes a cluster
     * message that has its name for its own message, and posts no security event for it.
     *
     * @param serverId          the identifier that Jahia has for this node; it can be empty, because
     *                          the default {@code jahia.node.properties} gives it no value
     * @param generator         gives a name that no other node has
     * @param onMissingServerId gets the generated name of a cluster node that has no identifier
     * @return the identifier of a cluster node, a generated name when it has none, or
     *         {@link #STANDALONE_NODE} on a standalone server
     */
    static String nodeName(boolean isClusterActivated, String serverId, Supplier<String> generator,
                           Consumer<String> onMissingServerId) {
        if (!isClusterActivated) {
            return STANDALONE_NODE;
        }
        if (serverId != null && !serverId.isBlank()) {
            return serverId;
        }
        String generated = generator.get();
        onMissingServerId.accept(generated);
        return generated;
    }

    /** A random name, new for each call. It holds no data of the server. */
    static String generatedNodeName() {
        return GENERATED_NODE_PREFIX + UUID.randomUUID().toString().substring(0, GENERATED_SUFFIX_LENGTH);
    }
}
