package io.a1ex.server.api;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class DesktopEndpointsTest {
    @Test void disconnectedStreamCannotBeRewrittenAsJson() throws IOException {
        var output = new MockHttpServletResponse();
        output.setContentType("text/event-stream");
        output.getWriter().write(":ping\n\n");
        output.flushBuffer();
        var handler = new GlobalExceptionHandler();
        assertThat(handler.unexpected(new IOException("socket closed"), output)).isNull();
        assertThat(output.getContentAsString()).isEqualTo(":ping\n\n");
        assertThat(output.getStatus()).isEqualTo(200);
    }

    @Test void missingBundleReturnsNotFound() throws IOException {
        var resource = mock(Resource.class);
        assertThat(new SpaController(resource).index().getStatusCode().value()).isEqualTo(404);
        verify(resource, never()).getInputStream();
    }

    @Test void readsUtf8AndClosesTheEntryStream() throws IOException {
        var resource = mock(Resource.class);
        var input = spy(new ByteArrayInputStream("入口".getBytes(StandardCharsets.UTF_8)));
        when(resource.exists()).thenReturn(true);
        when(resource.getInputStream()).thenReturn(input);
        assertThat(new SpaController(resource).index().getBody()).isEqualTo("入口");
        verify(input).close();
    }

    @Test void shutdownRequiresLoopbackAndMatchingOriginOrLauncherCredential() {
        var controller = new SystemController(null, null, null, null, null, null, null, null, null, "private-token");
        var req = new MockHttpServletRequest();
        req.setLocalPort(18789);
        req.addHeader("Host", "127.0.0.1:18789");
        assertThat(controller.authorized(req)).isFalse();
        req.addHeader("Origin", "http://127.0.0.1:18789");
        assertThat(controller.authorized(req)).isTrue();
        req.removeHeader("Origin");
        req.addHeader("X-A1ex-Shutdown-Token", "private-token");
        assertThat(controller.authorized(req)).isTrue();
        req.addHeader("X-A1ex-Instance-Id", "other-instance");
        assertThat(controller.authorized(req)).isFalse();
        req.removeHeader("X-A1ex-Instance-Id");
        req.setRemoteAddr("192.168.1.1");
        assertThat(controller.authorized(req)).isFalse();
        req.setRemoteAddr("127.0.0.1");
        req.addHeader("Origin", "http://localhost:5173");
        assertThat(controller.authorized(req)).isFalse();
        req.removeHeader("Origin");
        req.removeHeader("Host");
        req.addHeader("Host", "unexpected.example:18789");
        assertThat(controller.authorized(req)).isFalse();
    }
}
