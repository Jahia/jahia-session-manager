package org.jahia.community.sessionmanager.cluster;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.core.IMap;
import com.hazelcast.core.ITopic;
import com.hazelcast.core.Message;
import com.hazelcast.core.MessageListener;
import org.jahia.community.sessionmanager.core.Fixtures;
import org.jahia.community.sessionmanager.core.SessionRecord;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
public class HazelcastClusterChannelTest {

    private final HazelcastInstance hazelcast = mock(HazelcastInstance.class);
    private final IMap<String, String> map = mock(IMap.class);
    private final ITopic<String> topic = mock(ITopic.class);
    private final List<String> received = new ArrayList<>();
    private final SessionRecord sessionRecord = Fixtures.newRecord("id-1", Fixtures.ALICE, "node-a", 5_000L);
    private ClusterChannel channel;

    @Before
    public void setUp() {
        when(hazelcast.<String, String>getMap(HazelcastClusterChannel.SESSIONS_MAP)).thenReturn(map);
        when(hazelcast.<String>getTopic(HazelcastClusterChannel.MESSAGES_TOPIC)).thenReturn(topic);
        when(topic.addMessageListener(any())).thenReturn("listener-1");
        channel = HazelcastChannels.open(hazelcast, received::add);
    }

    @Test
    public void sharesASessionAsTextForTheTimeOfItsTimeout() {
        channel.publish(sessionRecord);

        verify(map).setAsync(sessionRecord.getRef(), sessionRecord.encode(), 1800L, TimeUnit.SECONDS);
        assertThat(channel.isClusterWide()).isTrue();
    }

    @Test
    public void sharesASessionWithoutATimeoutForOneDay() {
        channel.publish(sessionRecord.seenAt(5_000L, "", "", -1));

        verify(map).setAsync(any(), any(), org.mockito.ArgumentMatchers.eq(86_400L),
                org.mockito.ArgumentMatchers.eq(TimeUnit.SECONDS));
    }

    @Test
    public void removesASessionFromTheSharedList() {
        channel.retract(sessionRecord.getRef());

        verify(map).removeAsync(sessionRecord.getRef());
    }

    @Test
    public void readsTheSharedSessionsAndSkipsWhatItCannotRead() {
        when(map.entrySet()).thenReturn(Set.of(Map.entry(sessionRecord.getRef(), sessionRecord.encode()),
                Map.entry("another-key", "garbage")));

        assertThat(channel.records()).singleElement()
                .satisfies(read -> assertThat(read.getRef()).isEqualTo(sessionRecord.getRef()));
    }

    @Test
    public void skipsASessionThatIsNotUnderItsOwnReference() {
        SessionRecord other = Fixtures.newRecord("id-2", Fixtures.BOB, "node-b", 5_000L);
        when(map.entrySet()).thenReturn(Set.of(Map.entry(other.getRef(), sessionRecord.encode()),
                Map.entry("not-a-reference", other.encode())));

        assertThat(channel.records()).isEmpty();
    }

    @Test
    public void sendsAndReceivesTheMessagesOfTheCluster() {
        channel.broadcast("S:ref");
        verify(topic).publish("S:ref");

        ArgumentCaptor<MessageListener<String>> listener = ArgumentCaptor.forClass(MessageListener.class);
        verify(topic).addMessageListener(listener.capture());
        Message<String> message = mock(Message.class);
        when(message.getMessageObject()).thenReturn("U:/users/alice");
        listener.getValue().onMessage(message);

        assertThat(received).containsExactly("U:/users/alice");
    }

    @Test
    public void stopsListeningWhenItCloses() {
        channel.close();

        verify(topic).removeMessageListener("listener-1");
    }
}
