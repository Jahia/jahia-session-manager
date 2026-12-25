package org.jahia.community.sessionmanager.core;

import org.junit.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class UserKeysTest {

    @Test
    public void aUserKeyIsAPathOfTheAcceptedLength() {
        assertThat(UserKeys.isUserKey("/users/ab/cd/alice")).isTrue();
        assertThat(UserKeys.isUserKey("/" + "a".repeat(UserKeys.MAX_LENGTH - 1))).isTrue();

        assertThat(UserKeys.isUserKey(null)).isFalse();
        assertThat(UserKeys.isUserKey("alice")).isFalse();
        assertThat(UserKeys.isUserKey("/" + "a".repeat(UserKeys.MAX_LENGTH))).isFalse();
    }
}
