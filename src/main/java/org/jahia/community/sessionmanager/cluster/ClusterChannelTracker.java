package org.jahia.community.sessionmanager.cluster;

import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceReference;
import org.osgi.util.tracker.ServiceTracker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Gives the cluster channel to use now. It follows the Hazelcast instance that Jahia registers as
 * an OSGi service in cluster mode, by the name of its class, so this class loads on a standalone
 * server too. Without that service, the channel is local only.
 */
public class ClusterChannelTracker {

    static final String HAZELCAST_INSTANCE = "com.hazelcast.core.HazelcastInstance";

    private static final Logger LOGGER = LoggerFactory.getLogger(ClusterChannelTracker.class);
    private static final ClusterChannel LOCAL_ONLY = new LocalOnlyChannel();

    private final AtomicReference<ClusterChannel> channel = new AtomicReference<>(LOCAL_ONLY);
    private final Consumer<String> onMessage;
    /** The Hazelcast instance behind the channel, or nothing with the local channel. */
    private final AtomicReference<Object> inUse = new AtomicReference<>();
    private ServiceTracker<Object, Object> tracker;

    public ClusterChannelTracker(Consumer<String> onMessage) {
        this.onMessage = onMessage;
    }

    public void open(BundleContext bundleContext) {
        tracker = new ServiceTracker<>(bundleContext, HAZELCAST_INSTANCE, null) {
            @Override
            public Object addingService(ServiceReference<Object> reference) {
                Object hazelcast = super.addingService(reference);
                use(hazelcast);
                return hazelcast;
            }

            @Override
            public void removedService(ServiceReference<Object> reference, Object service) {
                releaseIfInUse(service);
                super.removedService(reference, service);
            }
        };
        tracker.open();
    }

    public void close() {
        if (tracker != null) {
            tracker.close();
            tracker = null;
        }
        release();
    }

    public ClusterChannel get() {
        return channel.get();
    }

    void use(Object hazelcast) {
        try {
            replace(HazelcastChannels.open(hazelcast, onMessage));
            inUse.set(hazelcast);
            LOGGER.info("Session manager shares the sessions with the other cluster nodes");
        } catch (LinkageError | RuntimeException e) {
            LOGGER.warn("Session manager cannot use Hazelcast, the session list covers this node only: {}",
                    e.toString());
        }
    }

    void release() {
        inUse.set(null);
        replace(LOCAL_ONLY);
    }

    /** Another Hazelcast instance can come and go: only the end of the one in use matters. */
    void releaseIfInUse(Object hazelcast) {
        if (inUse.compareAndSet(hazelcast, null)) {
            replace(LOCAL_ONLY);
        }
    }

    private void replace(ClusterChannel next) {
        ClusterChannel previous = channel.getAndSet(next);
        try {
            previous.close();
        } catch (RuntimeException e) {
            LOGGER.debug("Could not close the previous cluster channel", e);
        }
    }
}
