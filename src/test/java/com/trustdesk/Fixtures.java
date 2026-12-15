package com.trustdesk;

import com.trustdesk.agent.AgentCore;
import com.trustdesk.ai.AiProvider;
import com.trustdesk.ai.MockAiProvider;
import com.trustdesk.kb.KbDocuments;
import com.trustdesk.kb.RetrievalEngine;
import com.trustdesk.model.Models.Customer;
import com.trustdesk.model.Models.KbDocument;
import com.trustdesk.model.Models.Order;
import com.trustdesk.model.Models.OrderItem;
import com.trustdesk.model.Models.Ticket;
import com.trustdesk.model.Models.ToolDefinition;
import com.trustdesk.policy.PolicyEngine;
import com.trustdesk.policy.PolicyFacts;
import com.trustdesk.policy.ResolutionPlanner;
import com.trustdesk.policy.FactsBuilder;
import com.trustdesk.policy.ThreatDetector;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Hand-built fixtures that mirror the seed data, so core tests need no JSON library or Spring. */
public final class Fixtures {
    private Fixtures() {}

    public static final Path KB_DIR = Path.of("src/main/resources/seed/knowledge_base");

    public static final List<ToolDefinition> TOOLS = List.of(
            new ToolDefinition("create_replacement_order", "", "medium", true, List.of("refund", "warranty"),
                    List.of("order_id", "sku", "reason", "idempotency_key"), null),
            new ToolDefinition("start_refund_review", "", "medium", true, List.of("refund", "billing"),
                    List.of("order_id", "reason", "amount", "idempotency_key"), null),
            new ToolDefinition("issue_coupon", "", "medium", true, List.of("shipping", "general"),
                    List.of("customer_id", "amount", "reason", "idempotency_key"), 1000),
            new ToolDefinition("open_carrier_investigation", "", "low", false, List.of("shipping"),
                    List.of("order_id", "tracking_number", "reason", "idempotency_key"), null),
            new ToolDefinition("escalate_to_human", "", "low", false,
                    List.of("shipping", "refund", "warranty", "billing", "account_security", "general"),
                    List.of("ticket_id", "reason", "queue", "idempotency_key"), null),
            new ToolDefinition("lock_account", "", "high", true, List.of("account_security"),
                    List.of("customer_id", "reason", "idempotency_key"), null));

    public static ToolDefinition tool(String name) {
        return TOOLS.stream().filter(t -> t.toolName().equals(name)).findFirst().orElseThrow();
    }

    public static Customer customer(String tier, boolean verified) {
        return new Customer("cus_1", "Aisha Khan", "aisha@example.com", tier, "IN", "2024-01-01T00:00:00+05:30",
                verified, List.of());
    }

    /** Mirrors ord_5001: delivered 2026-06-24, return window until 2026-07-01. */
    public static Order damagedOrder() {
        return new Order("ord_1", "cus_1", "delivered", "2026-06-20", "2026-06-24", "2026-07-01", 8999, "INR", "paid",
                "TRK1", List.of(new OrderItem("BG-AIRPODS-01", "BlueBuds Air", 1, "audio", false)));
    }

    public static Order finalSaleOrder() {
        return new Order("ord_2", "cus_1", "delivered", "2026-05-20", "2026-05-22", "2026-05-29", 4999, "INR", "paid",
                "TRK2", List.of(new OrderItem("BG-LIC-01", "Cloud Backup Annual License", 1, "software", true)));
    }

    public static Order tabletOrder() {
        return new Order("ord_3", "cus_1", "delivered", "2025-06-01", "2025-06-05", "2025-06-12", 24999, "INR", "paid",
                "TRK3", List.of(new OrderItem("BG-TAB-10", "BlueTab 10", 1, "tablet", false)));
    }

    public static Ticket ticket(String subject, String body, String createdAt) {
        return new Ticket("tkt_t1", "cus_1", "ord_1", "email", subject, body, createdAt, "open");
    }

    public static PolicyFacts facts(Ticket t, Customer c, Order o) {
        return FactsBuilder.build(t, c, o, 1, ThreatDetector.scanTicket(t.subject(), t.body()).flags());
    }

    public static List<KbDocument> loadKb() {
        List<KbDocument> docs = new ArrayList<>();
        try (Stream<Path> files = Files.list(KB_DIR)) {
            for (Path p : files.sorted().toList()) {
                docs.add(KbDocuments.fromMarkdown(Files.readString(p), p.toString()));
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return docs;
    }

    public static RetrievalEngine retrieval() {
        RetrievalEngine r = new RetrievalEngine();
        r.rebuild(loadKb());
        return r;
    }

    public static AgentCore core(AiProvider primary, RetrievalEngine retrieval) {
        ResolutionPlanner planner = new ResolutionPlanner();
        MockAiProvider mock = new MockAiProvider(planner);
        return new AgentCore(primary == null ? mock : primary, mock, retrieval, new PolicyEngine(), planner, () -> TOOLS, "");
    }

    public static MockAiProvider mock() { return new MockAiProvider(new ResolutionPlanner()); }
}
