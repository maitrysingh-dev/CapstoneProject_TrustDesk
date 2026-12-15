package com.trustdesk.web;

import com.trustdesk.model.Models.Customer;
import com.trustdesk.model.Models.Order;
import com.trustdesk.model.Models.Ticket;
import com.trustdesk.model.Models.TriageResult;
import com.trustdesk.repo.ActionRepository;
import com.trustdesk.repo.CatalogRepository;
import com.trustdesk.repo.RunRepository;
import com.trustdesk.service.AgentService;
import com.trustdesk.service.TicketContextService;
import com.trustdesk.util.Dates;
import com.trustdesk.util.Ids;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class TicketController {
    private final CatalogRepository catalog;
    private final RunRepository runs;
    private final ActionRepository actions;
    private final TicketContextService context;
    private final AgentService agent;
    private final Authz authz;

    public TicketController(CatalogRepository catalog, RunRepository runs, ActionRepository actions,
                            TicketContextService context, AgentService agent, Authz authz) {
        this.catalog = catalog;
        this.runs = runs;
        this.actions = actions;
        this.context = context;
        this.agent = agent;
        this.authz = authz;
    }

    @GetMapping("/tickets")
    public Map<String, Object> list(HttpServletRequest req) {
        authz.user(req);
        List<Map<String, Object>> items = new ArrayList<>();
        for (Ticket t : catalog.listTickets()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ticket", t);
            catalog.findCustomer(t.customerId()).ifPresent(c -> m.put("customer_name", c.name()));
            runs.latestTriage(t.ticketId()).ifPresent(tr -> m.put("latest_triage", tr));
            items.add(m);
        }
        return Map.of("count", items.size(), "tickets", items);
    }

    @GetMapping("/tickets/{id}")
    public Map<String, Object> get(@PathVariable String id, HttpServletRequest req) {
        authz.user(req);
        Ticket t = context.ticket(id);
        Customer c = catalog.findCustomer(t.customerId()).orElse(null);
        Order o = catalog.findOrder(t.orderId()).orElse(null);
        TriageResult tr = runs.latestTriage(id).orElse(null);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ticket", t);
        m.put("customer", c);
        m.put("order", o);
        m.put("latest_triage", tr);
        m.put("drafts", runs.listDrafts(id));
        m.put("tool_actions", actions.list(id));
        return m;
    }

    @PostMapping("/tickets")
    public ResponseEntity<Ticket> create(@RequestBody Map<String, Object> body, HttpServletRequest req) {
        authz.user(req);
        String customerId = str(body, "customer_id");
        String subject = str(body, "subject");
        String text = str(body, "body");
        if (customerId == null || subject == null || text == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "customer_id, subject and body are required");
        }
        if (catalog.findCustomer(customerId).isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Unknown customer_id " + customerId);
        }
        String orderId = str(body, "order_id");
        if (orderId != null) {
            Order o = catalog.findOrder(orderId).orElse(null);
            if (o == null || !customerId.equals(o.customerId())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "order_id does not belong to this customer");
            }
        }
        String createdAt = str(body, "created_at");
        Ticket t = new Ticket(Ids.next("tkt"), customerId, orderId, str(body, "channel") == null ? "web" : str(body, "channel"),
                subject, text, createdAt == null ? Dates.nowIso() : createdAt, "open");
        catalog.insertTicket(t);
        return ResponseEntity.status(HttpStatus.CREATED).body(t);
    }

    @PostMapping("/tickets/{id}/triage")
    public Map<String, Object> triage(@PathVariable String id, HttpServletRequest req) {
        authz.require(req, "support_agent", "support_manager", "admin");
        return agent.triage(id);
    }

    @PostMapping("/tickets/{id}/draft-reply")
    public Map<String, Object> draft(@PathVariable String id, HttpServletRequest req) {
        authz.require(req, "support_agent", "support_manager", "admin");
        return agent.draft(id);
    }

    @GetMapping("/tickets/{id}/drafts")
    public Map<String, Object> drafts(@PathVariable String id, HttpServletRequest req) {
        authz.user(req);
        context.ticket(id);
        return Map.of("drafts", runs.listDrafts(id));
    }

    private static String str(Map<String, Object> m, String k) {
        Object v = m.get(k);
        return v == null || v.toString().isBlank() ? null : v.toString();
    }
}
