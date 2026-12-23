package org.jahia.community.sessionmanager.core;

import org.junit.Test;

import javax.servlet.http.HttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class ClientInfoTest {

    @Test
    public void readsTheAddressOfTheContainerAndNotTheForwardedHeader() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRemoteAddr()).thenReturn("192.0.2.10");
        when(request.getHeader("User-Agent")).thenReturn("agent");

        ClientInfo client = ClientInfo.of(request);

        assertThat(client.getSourceIp()).isEqualTo("192.0.2.10");
        assertThat(client.getUserAgent()).isEqualTo("agent");
        verify(request, never()).getHeader("X-Forwarded-For");
    }

    @Test
    public void replacesControlCharactersOfTheUserAgent() {
        ClientInfo client = new ClientInfo("192.0.2.10", "a\r\nb\tc\u007fd");

        assertThat(client.getUserAgent()).isEqualTo("a  b c d");
    }

    @Test
    public void limitsTheLengthOfTheUserAgent() {
        ClientInfo client = new ClientInfo("192.0.2.10", "x".repeat(5_000));

        assertThat(client.getUserAgent()).hasSize(ClientInfo.MAX_USER_AGENT_LENGTH);
    }

    @Test
    public void acceptsMissingValues() {
        ClientInfo client = new ClientInfo(null, null);

        assertThat(client.getSourceIp()).isEmpty();
        assertThat(client.getUserAgent()).isEmpty();
    }
}
