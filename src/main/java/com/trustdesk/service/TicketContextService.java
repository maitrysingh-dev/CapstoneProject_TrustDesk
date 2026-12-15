package com.trustdesk.service;

import com.trustdesk.agent.AgentCore.CaseData;
import com.trustdesk.model.Models.Ticket;
import com.trustdesk.policy.FactsBuilder;
import com.trustdesk.policy.PolicyFacts;
import com.trustdesk.policy.ThreatDetector;
import com.trustdesk.repo.CatalogRepository;
import com.trustdesk.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Loads a ticket with its linked customer and order. */
@Service
public class TicketContextService {
    private final CatalogRepository catalog;

    public TicketContextService(CatalogRepository catalog) { this.catalog = catalog; }

    public Ticket ticket(String ticketId) {
        return catalog.findTicket(ticketId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "TICKET_NOT_FOUND", "No ticket with id " + ticketId));
    }

    public CaseData load(String ticketId) {
        Ticket t = ticket(ticketId);
        var customer = catalog.findCustomer(t.customerId()).orElse(null);
        var order = catalog.findOrder(t.orderId()).orElse(null);
        long orders = catalog.countOrdersForCustomer(t.customerId());
        return new CaseData(t, customer, order, orders);
    }

    public PolicyFacts facts(CaseData d) {
        ThreatDetector.Scan scan = ThreatDetector.scanTicket(d.ticket().subject(), d.ticket().body());
        return FactsBuilder.build(d.ticket(), d.customer(), d.order(), d.customerOrderCount(), scan.flags());
    }
}
