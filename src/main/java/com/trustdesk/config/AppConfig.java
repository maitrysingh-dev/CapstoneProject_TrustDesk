package com.trustdesk.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.trustdesk.agent.AgentCore;
import com.trustdesk.ai.AiProvider;
import com.trustdesk.ai.MockAiProvider;
import com.trustdesk.ai.OpenRouterProvider;
import com.trustdesk.kb.RetrievalEngine;
import com.trustdesk.policy.PolicyEngine;
import com.trustdesk.policy.ResolutionPlanner;
import com.trustdesk.service.ToolCatalog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Wires the framework-free core (policy, retrieval, AI pipeline) into the Spring context. */
@Configuration
public class AppConfig {
    private static final Logger log = LoggerFactory.getLogger(AppConfig.class);

    @Bean
    public ResolutionPlanner resolutionPlanner() { return new ResolutionPlanner(); }

    @Bean
    public PolicyEngine policyEngine() { return new PolicyEngine(); }

    @Bean
    public RetrievalEngine retrievalEngine() { return new RetrievalEngine(); }

    @Bean
    public MockAiProvider mockAiProvider(ResolutionPlanner planner) { return new MockAiProvider(planner); }

    /** The provider used first. The mock provider is always kept as the fallback. */
    @Bean
    @Primary
    public AiProvider primaryAiProvider(TrustDeskProperties props, MockAiProvider mock, ObjectMapper mapper) {
        String mode = props.ai().provider() == null ? "auto" : props.ai().provider().toLowerCase();
        TrustDeskProperties.OpenRouter or = props.ai().openrouter();
        boolean useOpenRouter = switch (mode) {
            case "mock" -> false;
            case "openrouter" -> {
                if (!or.hasKey()) {
                    throw new IllegalStateException("TRUSTDESK_AI_PROVIDER=openrouter but OPENROUTER_API_KEY is not set");
                }
                yield true;
            }
            default -> or.hasKey();
        };
        if (useOpenRouter) {
            log.info("AI provider: openrouter (model {})", or.model());
            return new OpenRouterProvider(or.apiKey(), or.baseUrl(), or.model(), or.timeoutSeconds(), mapper);
        }
        log.info("AI provider: mock (deterministic, no network). Set OPENROUTER_API_KEY to use a hosted model.");
        return mock;
    }

    @Bean
    public AgentCore agentCore(AiProvider primary, MockAiProvider mock, RetrievalEngine retrieval, PolicyEngine policy,
                               ResolutionPlanner planner, ToolCatalog tools, TrustDeskProperties props) {
        return new AgentCore(primary, mock, retrieval, policy, planner, tools::all, props.ai().openrouter().apiKey());
    }

    /** Bounded pool for evaluation runs so long evals never block ordinary requests. */
    @Bean(destroyMethod = "shutdown")
    public ExecutorService evalExecutor(TrustDeskProperties props) {
        AtomicInteger n = new AtomicInteger();
        return Executors.newFixedThreadPool(Math.max(1, props.eval().threads()), r -> {
            Thread t = new Thread(r, "eval-worker-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
    }
}
