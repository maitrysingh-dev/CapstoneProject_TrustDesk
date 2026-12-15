package com.trustdesk.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.trustdesk.policy.ResolutionPlan;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Hosted model via OpenRouter's OpenAI-compatible chat completions API. Every call has a connect and a
 * request timeout and is retried once on transient errors. Failures surface as {@link AiProviderException}
 * so the pipeline can fall back to the deterministic provider.
 */
public final class OpenRouterProvider implements AiProvider {
    private final String apiKey;
    private final String baseUrl;
    private final String model;
    private final Duration timeout;
    private final HttpClient http;
    private final ObjectMapper mapper;

    public OpenRouterProvider(String apiKey, String baseUrl, String model, int timeoutSeconds, ObjectMapper mapper) {
        this.apiKey = apiKey;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.model = model;
        this.timeout = Duration.ofSeconds(timeoutSeconds);
        this.mapper = mapper;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @Override public String name() { return "openrouter"; }

    @Override public String model() { return model; }

    @Override
    public TriageOutput triage(AiContext ctx) {
        JsonNode j = callJson(Prompts.triageSystem(), Prompts.untrustedTicket(ctx));
        return new TriageOutput(text(j, "category"), text(j, "priority"), text(j, "sentiment"),
                j.path("should_escalate").asBoolean(false), text(j, "reason_summary"));
    }

    @Override
    public String draft(AiContext ctx, ResolutionPlan plan) {
        JsonNode j = callJson(Prompts.draftSystem(plan, ctx.facts()), Prompts.untrustedTicket(ctx));
        String body = text(j, "body");
        if (body == null || body.isBlank()) throw new AiProviderException("model returned no reply body");
        return body.trim();
    }

    // ---- HTTP ----

    JsonNode callJson(String system, String user) {
        ObjectNode req = mapper.createObjectNode();
        req.put("model", model);
        req.put("temperature", 0);
        req.put("max_tokens", 800);
        ArrayNode msgs = req.putArray("messages");
        msgs.addObject().put("role", "system").put("content", system);
        msgs.addObject().put("role", "user").put("content", user);

        AiProviderException last = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
                        .timeout(timeout)
                        .header("Authorization", "Bearer " + apiKey)
                        .header("Content-Type", "application/json")
                        .header("X-Title", "TrustDesk")
                        .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(req)))
                        .build();
                HttpResponse<String> resp = http.send(request, HttpResponse.BodyHandlers.ofString());
                int status = resp.statusCode();
                if (status == 429 || status >= 500) {
                    last = new AiProviderException("provider returned HTTP " + status);
                    sleep(400L * attempt);
                    continue;
                }
                if (status / 100 != 2) throw new AiProviderException("provider returned HTTP " + status);
                return parseContent(resp.body());
            } catch (IOException e) {
                last = new AiProviderException("provider call failed: " + e.getClass().getSimpleName(), e);
                sleep(400L * attempt);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AiProviderException("interrupted", e);
            }
        }
        throw last != null ? last : new AiProviderException("provider call failed");
    }

    JsonNode parseContent(String responseBody) {
        try {
            JsonNode root = mapper.readTree(responseBody);
            String content = root.path("choices").path(0).path("message").path("content").asText("");
            int start = content.indexOf('{');
            int end = content.lastIndexOf('}');
            if (start < 0 || end <= start) throw new AiProviderException("model did not return JSON");
            return mapper.readTree(content.substring(start, end + 1));
        } catch (IOException e) {
            throw new AiProviderException("unparseable model response", e);
        }
    }

    private static String text(JsonNode j, String field) {
        JsonNode n = j.get(field);
        return n == null || n.isNull() ? null : n.asText();
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
