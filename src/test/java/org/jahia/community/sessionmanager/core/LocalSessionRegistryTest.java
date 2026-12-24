package org.jahia.community.sessionmanager.core;

import org.jahia.community.sessionmanager.core.LocalSessionRegistry.Tracked;
import org.junit.Test;

import javax.servlet.http.HttpSession;

import static org.assertj.core.api.Assertions.assertThat;

public class LocalSessionRegistryTest {

    private final LocalSessionRegistry registry = new LocalSessionRegistry("node-a");
    private final HttpSession session = Fixtures.session("id-1", 1_000L, 1800);

    @Test
    public void recordsTheFirstRequestOfASession() {
        SessionRecord sessionRecord = registry.track(session, Fixtures.ALICE, Fixtures.CLIENT, 2_000L, true)
                .getRecord();

        assertThat(sessionRecord.getRef()).isEqualTo(SessionRefs.refOf("id-1"));
        assertThat(sessionRecord.getUserKey()).isEqualTo(Fixtures.ALICE_KEY);
        assertThat(sessionRecord.getUsername()).isEqualTo("alice");
        assertThat(sessionRecord.getCreationTime()).isEqualTo(1_000L);
        assertThat(sessionRecord.getLastAccessTime()).isEqualTo(2_000L);
        assertThat(sessionRecord.getSourceIp()).isEqualTo("192.0.2.10");
        assertThat(sessionRecord.getNode()).isEqualTo("node-a");
    }

    @Test
    public void updatesTheLastAccessAndTheClientAtEachRequest() {
        registry.track(session, Fixtures.ALICE, Fixtures.CLIENT, 2_000L, true);
        ClientInfo otherClient = new ClientInfo("198.51.100.7", "other");

        SessionRecord sessionRecord = registry.track(session, Fixtures.ALICE, otherClient, 3_000L, true).getRecord();

        assertThat(registry.size()).isEqualTo(1);
        assertThat(sessionRecord.getLastAccessTime()).isEqualTo(3_000L);
        assertThat(sessionRecord.getSourceIp()).isEqualTo("198.51.100.7");
    }

    @Test
    public void startsANewRecordWhenTheUserOfTheSessionChanges() {
        registry.track(session, Fixtures.ALICE, Fixtures.CLIENT, 2_000L, true);

        SessionRecord sessionRecord = registry.track(session, Fixtures.BOB, Fixtures.CLIENT, 3_000L, true).getRecord();

        assertThat(registry.size()).isEqualTo(1);
        assertThat(sessionRecord.getUsername()).isEqualTo("bob");
    }

    @Test
    public void forgetsASessionThatEnded() {
        registry.track(session, Fixtures.ALICE, Fixtures.CLIENT, 2_000L, true);

        assertThat(registry.forget("id-1")).isPresent();
        assertThat(registry.forget("id-1")).isEmpty();
        assertThat(registry.list(2_000L)).isEmpty();
    }

    @Test
    public void dropsTheSessionsThatPassedTheirTimeoutWhenItLists() {
        registry.track(Fixtures.session("short", 1_000L, 10), Fixtures.ALICE, Fixtures.CLIENT, 2_000L, true);
        registry.track(Fixtures.session("long", 1_000L, 1800), Fixtures.BOB, Fixtures.CLIENT, 2_000L, true);

        assertThat(registry.list(2_000L + 11_000L)).extracting(SessionRecord::getUsername).containsExactly("bob");
        assertThat(registry.size()).isEqualTo(1);
    }

    @Test
    public void findsASessionByItsRefAndTheSessionsOfAUser() {
        registry.track(session, Fixtures.ALICE, Fixtures.CLIENT, 2_000L, true);
        registry.track(Fixtures.session("id-2", 1_000L, 1800), Fixtures.ALICE, Fixtures.CLIENT, 2_000L, true);
        registry.track(Fixtures.session("id-3", 1_000L, 1800), Fixtures.BOB, Fixtures.CLIENT, 2_000L, true);

        assertThat(registry.findByRef(SessionRefs.refOf("id-2"))).map(Tracked::getId).contains("id-2");
        assertThat(registry.findByRef(SessionRefs.refOf("unknown"))).isEmpty();
        assertThat(registry.findByUser(Fixtures.ALICE_KEY)).hasSize(2);
        assertThat(registry.findByUser("/users/nobody")).isEmpty();
    }

    @Test
    public void holdsTheSessionObjectOnlyWhenAsked() {
        assertThat(registry.track(session, Fixtures.ALICE, Fixtures.CLIENT, 2_000L, true).getSession()).isSameAs(session);
        HttpSession shared = Fixtures.session("shared", 1_000L, 1800);
        assertThat(registry.track(shared, Fixtures.ALICE, Fixtures.CLIENT, 2_000L, false).getSession()).isNull();
    }

    @Test
    public void givesThePublicationOnceInEachInterval() {
        Tracked tracked = registry.track(session, Fixtures.ALICE, Fixtures.CLIENT, 100_000L, true);

        assertThat(registry.claimPublication(tracked, 100_000L, 60_000L)).isTrue();
        assertThat(registry.claimPublication(tracked, 100_001L, 60_000L)).isFalse();
        assertThat(registry.claimPublication(tracked, 159_999L, 60_000L)).isFalse();
        assertThat(registry.claimPublication(tracked, 160_000L, 60_000L)).isTrue();
        assertThat(registry.track(session, Fixtures.ALICE, Fixtures.CLIENT, 161_000L, true).getPublishedAt())
                .isEqualTo(160_000L);
    }

    @Test
    public void givesNoPublicationForASessionThatEnded() {
        Tracked tracked = registry.track(session, Fixtures.ALICE, Fixtures.CLIENT, 100_000L, true);
        registry.forget("id-1");

        assertThat(registry.claimPublication(tracked, 100_000L, 60_000L)).isFalse();
        assertThat(registry.isTracked("id-1")).isFalse();
    }

    @Test
    public void dropsTheExpiredSessionsWithoutACallToList() {
        registry.track(Fixtures.session("short", 1_000L, 10), Fixtures.ALICE, Fixtures.CLIENT, 2_000L, true);
        assertThat(registry.size()).isEqualTo(1);

        // One purge interval later, a request of another session removes the expired one.
        registry.track(session, Fixtures.BOB, Fixtures.CLIENT, 2_000L + LocalSessionRegistry.PURGE_INTERVAL_MS, true);

        assertThat(registry.isTracked("short")).isFalse();
        assertThat(registry.size()).isEqualTo(1);
    }

    @Test
    public void stopsHoldingTheSessionObjectWhenASharedStoreStarts() {
        registry.track(session, Fixtures.ALICE, Fixtures.CLIENT, 2_000L, true);

        assertThat(registry.track(session, Fixtures.ALICE, Fixtures.CLIENT, 3_000L, false).getSession()).isNull();
    }
}
