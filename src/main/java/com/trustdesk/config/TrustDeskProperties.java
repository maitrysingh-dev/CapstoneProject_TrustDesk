package com.trustdesk.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "trustdesk")
public record TrustDeskProperties(Ai ai, Auth auth, Eval eval) {

    public record Ai(String provider, OpenRouter openrouter) {}

    public record OpenRouter(String apiKey, String baseUrl, String model, int timeoutSeconds) {
        public boolean hasKey() { return apiKey != null && !apiKey.isBlank(); }
    }

    public record Auth(String agentToken, String managerToken, String adminToken) {}

    public record Eval(int threads, String reportPath) {}
}
