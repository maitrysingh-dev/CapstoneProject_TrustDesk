package com.trustdesk.seed;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trustdesk.kb.KbDocuments;
import com.trustdesk.kb.RetrievalEngine;
import com.trustdesk.model.Models.Customer;
import com.trustdesk.model.Models.EvalCase;
import com.trustdesk.model.Models.Ticket;
import com.trustdesk.model.Models.ToolDefinition;
import com.trustdesk.repo.CatalogRepository;
import com.trustdesk.repo.KnowledgeRepository;
import com.trustdesk.service.ToolCatalog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Loads the provided Airtribe data (customers, orders, tickets, tool catalog, eval cases, knowledge base).
 * Document IDs such as KB-REFUND-001 are preserved exactly because the evals depend on them.
 * Seeding is idempotent: existing rows are never overwritten.
 */
@Component
@org.springframework.core.annotation.Order(1)
public class DataSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final CatalogRepository catalog;
    private final KnowledgeRepository kb;
    private final RetrievalEngine retrieval;
    private final ToolCatalog toolCatalog;
    private final ObjectMapper mapper;

    public DataSeeder(CatalogRepository catalog, KnowledgeRepository kb, RetrievalEngine retrieval,
                      ToolCatalog toolCatalog, ObjectMapper mapper) {
        this.catalog = catalog;
        this.kb = kb;
        this.retrieval = retrieval;
        this.toolCatalog = toolCatalog;
        this.mapper = mapper;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (catalog.countCustomers() == 0) {
            for (Customer c : read("seed/customers.json", new TypeReference<List<Customer>>() {})) catalog.upsertCustomer(c);
        }
        if (catalog.countOrders() == 0) {
            for (var o : read("seed/orders.json", new TypeReference<List<com.trustdesk.model.Models.Order>>() {})) {
                catalog.upsertOrder(o);
            }
        }
        if (catalog.countTickets() == 0) {
            // expected_* labels in tickets.json are ignored (not part of the Ticket record) so the AI path never sees them.
            for (Ticket t : read("seed/tickets.json", new TypeReference<List<Ticket>>() {})) catalog.upsertTicket(t);
        }
        for (ToolDefinition t : read("seed/tool_actions.json", new TypeReference<List<ToolDefinition>>() {})) catalog.upsertTool(t);
        toolCatalog.reload();
        for (EvalCase c : readJsonLines("seed/eval_cases.jsonl")) catalog.upsertEvalCase(c);

        if (kb.count() == 0) {
            Resource[] docs = new PathMatchingResourcePatternResolver().getResources("classpath:seed/knowledge_base/*.md");
            Arrays.sort(docs, Comparator.comparing(Resource::getFilename));
            for (Resource r : docs) {
                String md = new String(r.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                kb.upsert(KbDocuments.fromMarkdown(md, "data/knowledge_base/" + r.getFilename()));
            }
        }
        retrieval.rebuild(kb.list());
        log.info("Seed data ready: {} customers, {} orders, {} tickets, {} KB documents ({} quarantined)",
                catalog.countCustomers(), catalog.countOrders(), catalog.countTickets(), kb.count(),
                kb.list().stream().filter(d -> !d.trusted()).count());
    }

    private <T> T read(String path, TypeReference<T> type) throws IOException {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return mapper.readValue(in, type);
        }
    }

    private List<EvalCase> readJsonLines(String path) throws IOException {
        String text = new String(new ClassPathResource(path).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return text.lines().filter(l -> !l.isBlank()).map(l -> {
            try {
                return mapper.readValue(l, EvalCase.class);
            } catch (IOException e) {
                throw new IllegalStateException("Bad eval case line: " + l, e);
            }
        }).toList();
    }
}
