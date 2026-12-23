package org.jahia.community.sessionmanager.cluster;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.core.IMap;
import com.hazelcast.core.ITopic;
import org.jahia.community.sessionmanager.core.Fixtures;
import org.junit.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
public class ClusterChannelTrackerTest {

    private final ClusterChannelTracker tracker = new ClusterChannelTracker(message -> { });

    private static HazelcastInstance hazelcast(ITopic<String> topic) {
        HazelcastInstance hazelcast = mock(HazelcastInstance.class);
        when(hazelcast.<String, String>getMap(anyString())).thenReturn(mock(IMap.class));
        when(hazelcast.<String>getTopic(anyString())).thenReturn(topic);
        when(topic.addMessageListener(any())).thenReturn("listener-1");
        return hazelcast;
    }

    @Test
    public void isLocalOnlyWithoutHazelcast() {
        ClusterChannel channel = tracker.get();

        assertThat(channel.isClusterWide()).isFalse();
        assertThat(channel.records()).isEmpty();
        assertThatCode(() -> {
            channel.publish(Fixtures.newRecord("id-1", Fixtures.ALICE, "node-a", 1L));
            channel.retract("ref");
            channel.broadcast("S:ref");
            channel.close();
        }).doesNotThrowAnyException();
    }

    @Test
    public void usesHazelcastWhenJahiaRegistersItAndGoesBackToLocalWhenItLeaves() {
        ITopic<String> topic = mock(ITopic.class);

        tracker.use(hazelcast(topic));
        assertThat(tracker.get().isClusterWide()).isTrue();

        tracker.release();
        assertThat(tracker.get().isClusterWide()).isFalse();
        verify(topic).removeMessageListener("listener-1");
    }

    @Test
    public void keepsTheChannelWhenAnotherHazelcastInstanceLeaves() {
        ITopic<String> topic = mock(ITopic.class);
        tracker.use(hazelcast(topic));

        tracker.releaseIfInUse(hazelcast(mock(ITopic.class)));

        assertThat(tracker.get().isClusterWide()).isTrue();
        verify(topic, never()).removeMessageListener(anyString());
    }

    @Test
    public void goesBackToLocalWhenTheHazelcastInstanceInUseLeaves() {
        ITopic<String> topic = mock(ITopic.class);
        HazelcastInstance inUse = hazelcast(topic);
        tracker.use(inUse);

        tracker.releaseIfInUse(inUse);

        assertThat(tracker.get().isClusterWide()).isFalse();
        verify(topic).removeMessageListener("listener-1");
    }

    @Test
    public void staysLocalWhenTheServiceIsNotAHazelcastInstance() {
        tracker.use("not hazelcast");

        assertThat(tracker.get().isClusterWide()).isFalse();
    }

    @Test
    public void closesWithoutHavingBeenOpened() {
        assertThatCode(tracker::close).doesNotThrowAnyException();
    }
}
