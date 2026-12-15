package com.trustdesk;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.trustdesk.ai.AiContext;
import com.trustdesk.ai.AiProviderException;
import com.trustdesk.ai.OpenRouterProvider;
import com.trustdesk.ai.TriageOutput;
import com.trustdesk.model.Models.Ticket;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Exercises the OpenRouter adapter against a local fake server: parsing, retries, and timeouts. */
class OpenRouterProviderTest {
    private HttpServer server;
    private final ObjectMapper mapper = new ObjectMapper();

    @AfterEach
    void stop() { if (server != null) server.stop(0); }

    private OpenRouterProvider provider(int timeoutSeconds) {
        return new OpenRouterProvider("test-key", "http://localhost:" + server.getAddress().getPort(), "test/model",
                timeoutSeconds, mapper);
    }

    private AiContext ctx() {
        Ticket t = Fixtures.ticket("Damaged", "The earbuds arrived cracked", "2026-06-28T10:15:00+05:30");
        var c = Fixtures.customer("standard", true);
        var o = Fixtures.damagedOrder();
        return new AiContext(t, c, o, Fixtures.facts(t, c, o), List.of());
    }

    private void serve(int status, String body, long sleepMs, AtomicInteger hits, AtomicReference<String> auth) throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/chat/completions", ex -> {
            hits.incrementAndGet();
            if (auth != null) auth.set(ex.getRequestHeaders().getFirst("Authorization"));
            ex.getRequestBody().readAllBytes();
            try { if (sleepMs > 0) Thread.sleep(sleepMs); } catch (InterruptedException ignored) { }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            try {
                ex.getResponseHeaders().add("Content-Type", "application/json");
                ex.sendResponseHeaders(status, bytes.length);
                ex.getResponseBody().write(bytes);
            } catch (java.io.IOException ignored) { /* client gave up (timeout test) */ }
            ex.close();
        });
        server.start();
    }

    @Test
    void parsesJsonEvenWhenWrappedInMarkdownFences() throws Exception {
        String content = "```json\\n{\\\"category\\\":\\\"refund\\\",\\\"priority\\\":\\\"medium\\\",\\\"sentiment\\\":\\\"frustrated\\\","
                + "\\\"should_escalate\\\":false,\\\"reason_summary\\\":\\\"Damaged on arrival\\\"}\\n```";
        AtomicInteger hits = new AtomicInteger();
        AtomicReference<String> auth = new AtomicReference<>();
        serve(200, "{\"choices\":[{\"message\":{\"content\":\"" + content + "\"}}]}", 0, hits, auth);

        TriageOutput out = provider(5).triage(ctx());
        assertThat(out.category()).isEqualTo("refund");
        assertThat(out.priority()).isEqualTo("medium");
        assertThat(out.shouldEscalate()).isFalse();
        assertThat(auth.get()).isEqualTo("Bearer test-key");
    }

    @Test
    void retriesOnceOnServerErrorThenFails() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        serve(500, "{}", 0, hits, null);
        assertThatThrownBy(() -> provider(5).triage(ctx())).isInstanceOf(AiProviderException.class);
        assertThat(hits.get()).isEqualTo(2);
    }

    @Test
    void slowProviderTimesOutInsteadOfHanging() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        serve(200, "{}", 4000, hits, null);
        long start = System.currentTimeMillis();
        assertThatThrownBy(() -> provider(1).triage(ctx())).isInstanceOf(AiProviderException.class);
        assertThat(System.currentTimeMillis() - start).isLessThan(8000);
    }

    @Test
    void nonJsonAnswerIsRejected() throws Exception {
        serve(200, "{\"choices\":[{\"message\":{\"content\":\"Sure! Happy to help.\"}}]}", 0, new AtomicInteger(), null);
        assertThatThrownBy(() -> provider(5).triage(ctx())).isInstanceOf(AiProviderException.class);
    }
}
