package org.jahia.community.sessionmanager.core;

import org.junit.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class SessionRecordTest {

    private final SessionRecord record = Fixtures.record("id-1", Fixtures.ALICE, "node-a", 5_000L);

    @Test
    public void decodesWhatItEncodes() {
        SessionRecord decoded = SessionRecord.decode(record.encode());

        assertThat(decoded).usingRecursiveComparison().isEqualTo(record);
    }

    @Test
    public void keepsEmptyTrailingFieldsWhenItDecodes() {
        SessionRecord empty = SessionRecord.builder().ref(SessionRefs.refOf("id")).userKey("/users/x").build();

        SessionRecord decoded = SessionRecord.decode(empty.encode());

        assertThat(decoded.getNode()).isEmpty();
        assertThat(decoded.getUsername()).isEmpty();
    }

    @Test
    public void aSeparatorInAValueDoesNotShiftTheFields() {
        SessionRecord hostile = SessionRecord.builder().ref(SessionRefs.refOf("id")).userKey("/users/x")
                .userAgent("a\u001fb\u001fc").node("node-a").build();

        SessionRecord decoded = SessionRecord.decode(hostile.encode());

        assertThat(decoded.getUserAgent()).isEqualTo("a b c");
        assertThat(decoded.getNode()).isEqualTo("node-a");
    }

    @Test
    public void returnsNullForTextThatIsNotARecord() {
        assertThat(SessionRecord.decode(null)).isNull();
        assertThat(SessionRecord.decode("")).isNull();
        assertThat(SessionRecord.decode("not\u001fa\u001frecord")).isNull();
        assertThat(SessionRecord.decode(record.encode().replace("5000", "soon"))).isNull();
        assertThat(SessionRecord.decode(record.encode().replace(record.getRef(), "no-ref"))).isNull();
    }

    @Test
    public void expiresAfterItsIdleTimeout() {
        // Last access at 5 s, timeout of 1800 s.
        assertThat(record.isExpiredAt(5_000L + 1_800_000L)).isFalse();
        assertThat(record.isExpiredAt(5_000L + 1_800_001L)).isTrue();
    }

    @Test
    public void neverExpiresWithoutATimeout() {
        SessionRecord noTimeout = record.seenAt(5_000L, "", "", 0);

        assertThat(noTimeout.isExpiredAt(Long.MAX_VALUE)).isFalse();
    }

    @Test
    public void seenAtReturnsACopyAndLeavesTheOriginalUnchanged() {
        SessionRecord later = record.seenAt(9_000L, "198.51.100.7", "other", 60);

        assertThat(later.getLastAccessTime()).isEqualTo(9_000L);
        assertThat(later.getSourceIp()).isEqualTo("198.51.100.7");
        assertThat(later.getMaxInactiveSeconds()).isEqualTo(60);
        assertThat(later.getCreationTime()).isEqualTo(record.getCreationTime());
        assertThat(record.getLastAccessTime()).isEqualTo(5_000L);
        assertThat(record.getSourceIp()).isEqualTo("192.0.2.10");
    }

    @Test
    public void requiresARefAndAUserKey() {
        assertThatThrownBy(() -> SessionRecord.builder().userKey("/users/x").build())
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> SessionRecord.builder().ref(SessionRefs.refOf("id")).build())
                .isInstanceOf(NullPointerException.class);
    }
}
