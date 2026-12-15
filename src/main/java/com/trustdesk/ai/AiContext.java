package com.trustdesk.ai;

import com.trustdesk.model.Models.Customer;
import com.trustdesk.model.Models.KbDocument;
import com.trustdesk.model.Models.Order;
import com.trustdesk.model.Models.Ticket;
import com.trustdesk.policy.PolicyFacts;

import java.util.List;

/** Everything a provider is allowed to see. {@code docs} contains only TRUSTED retrieved documents. */
public record AiContext(Ticket ticket, Customer customer, Order order, PolicyFacts facts, List<KbDocument> docs) {}
