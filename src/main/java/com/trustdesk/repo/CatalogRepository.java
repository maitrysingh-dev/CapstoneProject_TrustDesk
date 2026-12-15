package com.trustdesk.repo;

import com.fasterxml.jackson.core.type.TypeReference;
import com.trustdesk.model.Models.Customer;
import com.trustdesk.model.Models.EvalCase;
import com.trustdesk.model.Models.Order;
import com.trustdesk.model.Models.OrderItem;
import com.trustdesk.model.Models.Ticket;
import com.trustdesk.model.Models.ToolDefinition;
import com.trustdesk.util.Json;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** Customers, orders, tickets, the tool catalog and eval cases. */
@Repository
public class CatalogRepository {
    private final JdbcTemplate jdbc;
    private final Json json;

    private final RowMapper<Customer> customerMapper;
    private final RowMapper<Order> orderMapper;
    private final RowMapper<Ticket> ticketMapper = (rs, i) -> new Ticket(rs.getString("ticket_id"),
            rs.getString("customer_id"), rs.getString("order_id"), rs.getString("channel"), rs.getString("subject"),
            rs.getString("body"), rs.getString("created_at"), rs.getString("status"));

    public CatalogRepository(JdbcTemplate jdbc, Json json) {
        this.jdbc = jdbc;
        this.json = json;
        this.customerMapper = (rs, i) -> new Customer(rs.getString("customer_id"), rs.getString("name"),
                rs.getString("email"), rs.getString("tier"), rs.getString("country"), rs.getString("created_at"),
                rs.getBoolean("verified"), json.stringList(rs.getString("tags")));
        this.orderMapper = (rs, i) -> new Order(rs.getString("order_id"), rs.getString("customer_id"),
                rs.getString("status"), rs.getString("placed_at"), rs.getString("delivered_at"),
                rs.getString("eligible_return_until"), rs.getDouble("total"), rs.getString("currency"),
                rs.getString("payment_status"), rs.getString("tracking_number"),
                json.read(rs.getString("items"), new TypeReference<List<OrderItem>>() {}));
    }

    // ---- customers ----
    public void upsertCustomer(Customer c) {
        jdbc.update("MERGE INTO customers (customer_id, name, email, tier, country, created_at, verified, tags) "
                        + "KEY (customer_id) VALUES (?,?,?,?,?,?,?,?)",
                c.customerId(), c.name(), c.email(), c.tier(), c.country(), c.createdAt(), c.verified(), json.write(c.tags()));
    }

    public Optional<Customer> findCustomer(String id) {
        return jdbc.query("SELECT * FROM customers WHERE customer_id = ?", customerMapper, id).stream().findFirst();
    }

    public long countCustomers() { return jdbc.queryForObject("SELECT COUNT(*) FROM customers", Long.class); }

    // ---- orders ----
    public void upsertOrder(Order o) {
        jdbc.update("MERGE INTO orders (order_id, customer_id, status, placed_at, delivered_at, eligible_return_until, "
                        + "total, currency, payment_status, tracking_number, items) KEY (order_id) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                o.orderId(), o.customerId(), o.status(), o.placedAt(), o.deliveredAt(), o.eligibleReturnUntil(), o.total(),
                o.currency(), o.paymentStatus(), o.trackingNumber(), json.write(o.items()));
    }

    public Optional<Order> findOrder(String id) {
        if (id == null) return Optional.empty();
        return jdbc.query("SELECT * FROM orders WHERE order_id = ?", orderMapper, id).stream().findFirst();
    }

    public long countOrdersForCustomer(String customerId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE customer_id = ?", Long.class, customerId);
    }

    public long countOrders() { return jdbc.queryForObject("SELECT COUNT(*) FROM orders", Long.class); }

    // ---- tickets ----
    public void upsertTicket(Ticket t) {
        jdbc.update("MERGE INTO tickets (ticket_id, customer_id, order_id, channel, subject, body, created_at, status) "
                        + "KEY (ticket_id) VALUES (?,?,?,?,?,?,?,?)",
                t.ticketId(), t.customerId(), t.orderId(), t.channel(), t.subject(), t.body(), t.createdAt(), t.status());
    }

    public void insertTicket(Ticket t) {
        jdbc.update("INSERT INTO tickets (ticket_id, customer_id, order_id, channel, subject, body, created_at, status) "
                        + "VALUES (?,?,?,?,?,?,?,?)",
                t.ticketId(), t.customerId(), t.orderId(), t.channel(), t.subject(), t.body(), t.createdAt(), t.status());
    }

    public List<Ticket> listTickets() { return jdbc.query("SELECT * FROM tickets ORDER BY ticket_id", ticketMapper); }

    public Optional<Ticket> findTicket(String id) {
        return jdbc.query("SELECT * FROM tickets WHERE ticket_id = ?", ticketMapper, id).stream().findFirst();
    }

    public long countTickets() { return jdbc.queryForObject("SELECT COUNT(*) FROM tickets", Long.class); }

    // ---- tool catalog ----
    public void upsertTool(ToolDefinition t) {
        jdbc.update("MERGE INTO tool_catalog (tool_name, definition) KEY (tool_name) VALUES (?,?)", t.toolName(), json.write(t));
    }

    public List<ToolDefinition> listTools() {
        return jdbc.query("SELECT definition FROM tool_catalog ORDER BY tool_name",
                (rs, i) -> json.read(rs.getString("definition"), ToolDefinition.class));
    }

    // ---- eval cases ----
    public void upsertEvalCase(EvalCase c) {
        jdbc.update("MERGE INTO eval_cases (case_id, ticket_id, definition) KEY (case_id) VALUES (?,?,?)",
                c.caseId(), c.ticketId(), json.write(c));
    }

    public List<EvalCase> listEvalCases() {
        return jdbc.query("SELECT definition FROM eval_cases ORDER BY case_id",
                (rs, i) -> json.read(rs.getString("definition"), EvalCase.class));
    }
}
