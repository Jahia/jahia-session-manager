package org.jahia.community.sessionmanager.core;

import org.junit.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class SessionRefsTest {

    @Test
    public void refIsTheSha256OfTheSessionIdInHexadecimal() {
        // The SHA-256 test vector of "abc".
        assertThat(SessionRefs.refOf("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    public void refNeverContainsTheSessionId() {
        String id = "0123456789ABCDEF0123456789ABCDEF";
        assertThat(SessionRefs.refOf(id)).doesNotContain(id).hasSize(64);
    }

    @Test
    public void acceptsOnlySixtyFourLowercaseHexadecimalCharacters() {
        assertThat(SessionRefs.isRef(SessionRefs.refOf("x"))).isTrue();
        assertThat(SessionRefs.isRef(null)).isFalse();
        assertThat(SessionRefs.isRef("")).isFalse();
        assertThat(SessionRefs.isRef(SessionRefs.refOf("x").toUpperCase())).isFalse();
        assertThat(SessionRefs.isRef(SessionRefs.refOf("x") + "0")).isFalse();
        assertThat(SessionRefs.isRef("../" + SessionRefs.refOf("x").substring(3))).isFalse();
    }
}
