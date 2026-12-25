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

    @Test
    public void aUserPathIsInTheFolderOfTheUsersOfTheServerOrOfASite() {
        assertThat(UserKeys.isUserPath("/users/ab/cd/alice")).isTrue();
        assertThat(UserKeys.isUserPath("/users/root")).isTrue();
        assertThat(UserKeys.isUserPath("/sites/digitall/users/ab/cd/bob")).isTrue();

        assertThat(UserKeys.isUserPath(null)).isFalse();
        assertThat(UserKeys.isUserPath("/users")).isFalse();
        assertThat(UserKeys.isUserPath("/users/")).isFalse();
        assertThat(UserKeys.isUserPath("users/alice")).isFalse();
        assertThat(UserKeys.isUserPath("/users//alice")).isFalse();
        assertThat(UserKeys.isUserPath("/users/alice/")).isFalse();
        assertThat(UserKeys.isUserPath("/sites/users")).isFalse();
        assertThat(UserKeys.isUserPath("/sites//users/alice")).isFalse();
        assertThat(UserKeys.isUserPath("/sites/digitall/users")).isFalse();
        assertThat(UserKeys.isUserPath("/any text that is not a path of a user")).isFalse();
        assertThat(UserKeys.isUserPath("/sites/digitall/home")).isFalse();
        assertThat(UserKeys.isUserPath("/users/" + "a".repeat(UserKeys.MAX_PATH_LENGTH))).isFalse();
    }
}
