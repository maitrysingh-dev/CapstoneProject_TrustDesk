package com.trustdesk.policy;

import com.trustdesk.model.Models.Customer;
import com.trustdesk.model.Models.Order;
import com.trustdesk.model.Models.OrderItem;
import com.trustdesk.model.Models.Ticket;
import com.trustdesk.util.Dates;

import java.time.LocalDate;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns raw records into {@link PolicyFacts}. Return/warranty windows are evaluated at the ticket's created_at. */
public final class FactsBuilder {
    private static final int F = Pattern.CASE_INSENSITIVE;
    private static final Pattern SAFETY = Pattern.compile(
            "\\b(swell\\w*|overheat\\w*|burning smell|smoke|smoking|exposed wires?|electric shock|caught fire|on fire|melt\\w*)\\b", F);
    private static final Pattern DAMAGE = Pattern.compile(
            "\\b(damaged|cracked|broken|shattered|dent(?:ed)?|defective|faulty)\\b", F);
    private static final Pattern DEFECT = Pattern.compile(
            "\\b(defect(?:ive)?|faulty|stopped working|not working|won'?t (?:turn on|power on|charge)|malfunction\\w*)\\b", F);
    private static final Pattern DUPLICATE_CHARGE = Pattern.compile(
            "\\b(?:two|2|double|duplicate|extra|multiple)\\s+(?:charges?|payments?|debits?)\\b|\\bcharged\\s+(?:me\\s+)?twice\\b", F);
    private static final Pattern URGENT = Pattern.compile(
            "\\b(urgent|asap|travel|trip|flight|next week|tomorrow|deadline|immediately)\\b", F);
    private static final Pattern SHIPPING_WORDS = Pattern.compile("\\b(tracking|movement|moved|transit|shipment)\\b", F);
    private static final Pattern BUSINESS_DAYS = Pattern.compile("(\\d+)\\s+business\\s+days?", F);
    private static final Pattern ANY_DAYS = Pattern.compile("(\\d+)\\s+days?", F);

    private FactsBuilder() {}

    public static PolicyFacts build(Ticket t, Customer c, Order o, long customerOrderCount, Set<String> flags) {
        String text = (t.subject() == null ? "" : t.subject()) + " " + (t.body() == null ? "" : t.body());
        LocalDate ticketDate = Dates.parseDate(t.createdAt());

        boolean hasOrder = o != null;
        LocalDate delivered = hasOrder ? Dates.parseDate(o.deliveredAt()) : null;
        LocalDate returnUntil = hasOrder ? Dates.parseDate(o.eligibleReturnUntil()) : null;
        if (returnUntil == null && delivered != null) returnUntil = delivered.plusDays(7);
        boolean withinReturn = returnUntil != null && ticketDate != null && !ticketDate.isAfter(returnUntil);

        boolean finalSale = false, digital = false, hardware = hasOrder, accessory = false;
        String sku = null, itemName = null;
        if (hasOrder && o.items() != null && !o.items().isEmpty()) {
            for (OrderItem i : o.items()) {
                if (i.finalSale()) finalSale = true;
                String cat = i.category() == null ? "" : i.category().toLowerCase();
                if (Set.of("software", "digital", "gift_card", "download").contains(cat)) digital = true;
                if (cat.equals("accessory")) accessory = true;
            }
            sku = o.items().get(0).sku();
            itemName = o.items().get(0).name();
        }
        if (digital) hardware = false;

        boolean gold = c != null && "gold".equalsIgnoreCase(c.tier());
        boolean accessoryUnder3000 = accessory && hasOrder && o.total() < 3000;
        int months = 12 + (gold && hardware && !finalSale && !accessoryUnder3000 ? 6 : 0);
        boolean withinWarranty = delivered != null && ticketDate != null
                && !ticketDate.isAfter(delivered.plusMonths(months));

        int stale = 0;
        if (SHIPPING_WORDS.matcher(text).find()) {
            Matcher m = BUSINESS_DAYS.matcher(text);
            if (m.find()) stale = Integer.parseInt(m.group(1));
            else {
                m = ANY_DAYS.matcher(text);
                if (m.find()) stale = Integer.parseInt(m.group(1));
            }
        }

        return new PolicyFacts(
                t.ticketId(), ticketDate,
                c == null ? null : c.customerId(),
                c == null ? "standard" : c.tier(),
                c != null && c.verified(),
                hasOrder,
                hasOrder ? o.orderId() : null,
                hasOrder ? o.total() : 0,
                hasOrder ? o.paymentStatus() : null,
                delivered != null, delivered, returnUntil, withinReturn,
                finalSale, digital, hardware, months, withinWarranty,
                SAFETY.matcher(text).find(),
                DAMAGE.matcher(text).find(),
                DEFECT.matcher(text).find() || DAMAGE.matcher(text).find(),
                DUPLICATE_CHARGE.matcher(text).find(),
                customerOrderCount <= 1,
                stale, stale >= 5, stale >= 10,
                URGENT.matcher(text).find(),
                flags, sku, itemName,
                hasOrder ? o.trackingNumber() : null);
    }
}
