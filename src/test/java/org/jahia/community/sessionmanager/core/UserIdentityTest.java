package org.jahia.community.sessionmanager.core;

import org.junit.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class UserIdentityTest {

    @Test
    public void keepsTheKeyAndTheName() {
        UserIdentity user = new UserIdentity("/users/ab/cd/alice", "alice");

        assertThat(user.userKey()).isEqualTo("/users/ab/cd/alice");
        assertThat(user.username()).isEqualTo("alice");
    }

    @Test
    public void requiresAUserKey() {
        assertThatThrownBy(() -> new UserIdentity(null, "alice")).isInstanceOf(NullPointerException.class)
                .hasMessage("userKey");
    }

    @Test
    public void acceptsAMissingUsername() {
        UserIdentity user = new UserIdentity("/users/ab/cd/alice", null);

        assertThat(user.username()).isEmpty();
    }
}
