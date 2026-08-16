package com.whatsflow.campaign.service;

import com.whatsflow.customer.domain.Customer;
import com.whatsflow.customer.domain.CustomerSegment;
import com.whatsflow.customer.domain.CustomerSegmentRule;
import com.whatsflow.customer.repository.CustomerRepository;
import com.whatsflow.customer.repository.CustomerSegmentRepository;
import com.whatsflow.customer.repository.CustomerSegmentRuleRepository;
import com.whatsflow.exception.NotFoundException;
import com.whatsflow.tenant.TenantContext;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class CampaignSegmentationService {
    private final CustomerSegmentRepository segments;
    private final CustomerSegmentRuleRepository rules;
    private final CustomerRepository customers;

    public CampaignSegmentationService(CustomerSegmentRepository segments,
                                       CustomerSegmentRuleRepository rules,
                                       CustomerRepository customers) {
        this.segments = segments;
        this.rules = rules;
        this.customers = customers;
    }

    @Transactional
    public CustomerSegment create(String name, String description, String matchType, List<Map<String, String>> ruleDefs) {
        UUID tenantId = TenantContext.requireTenantId();
        CustomerSegment s = new CustomerSegment();
        s.setTenantId(tenantId);
        s.setName(name);
        s.setDescription(description);
        s.setMatchType(matchType == null ? "AND" : matchType.toUpperCase(Locale.ROOT));
        s.setStatus("ACTIVE");
        segments.save(s);
        int i = 0;
        if (ruleDefs != null) {
            for (Map<String, String> r : ruleDefs) {
                CustomerSegmentRule rule = new CustomerSegmentRule();
                rule.setTenantId(tenantId);
                rule.setSegmentId(s.getId());
                rule.setFieldName(r.get("field"));
                rule.setOperator(r.getOrDefault("operator", "EQ"));
                rule.setValueText(r.get("value"));
                rule.setSortOrder(i++);
                rules.save(rule);
            }
        }
        return s;
    }

    @Transactional(readOnly = true)
    public List<CustomerSegment> list() {
        return segments.findByTenantIdAndDeletedFalse(TenantContext.requireTenantId());
    }

    @Transactional(readOnly = true)
    public List<Customer> preview(UUID segmentId) {
        UUID tenantId = TenantContext.requireTenantId();
        CustomerSegment s = segments.findByIdAndTenantIdAndDeletedFalse(segmentId, tenantId)
                .orElseThrow(() -> new NotFoundException("Segment not found"));
        List<CustomerSegmentRule> segs = rules.findByTenantIdAndSegmentIdAndDeletedFalseOrderBySortOrderAsc(tenantId, segmentId);
        List<Customer> all = customers.findByTenantIdAndDeletedFalse(tenantId, PageRequest.of(0, 5000)).getContent();
        List<Customer> matched = new ArrayList<>();
        for (Customer c : all) {
            if (matches(c, segs, s.getMatchType())) matched.add(c);
        }
        return matched;
    }

    private boolean matches(Customer c, List<CustomerSegmentRule> segs, String matchType) {
        if (segs.isEmpty()) return true;
        boolean and = !"OR".equalsIgnoreCase(matchType);
        boolean any = false;
        for (CustomerSegmentRule r : segs) {
            boolean ok = eval(c, r);
            if (and && !ok) return false;
            if (!and && ok) any = true;
        }
        return and || any;
    }

    private boolean eval(Customer c, CustomerSegmentRule r) {
        String field = r.getFieldName() == null ? "" : r.getFieldName().toLowerCase(Locale.ROOT);
        String op = r.getOperator() == null ? "EQ" : r.getOperator().toUpperCase(Locale.ROOT);
        String expected = r.getValueText() == null ? "" : r.getValueText();
        String actual = switch (field) {
            case "optedin", "opt_in", "opted_in" -> String.valueOf(c.isOptedIn());
            case "blacklisted" -> String.valueOf(c.isBlacklisted());
            case "city", "tag", "type", "customertype", "customer_type" -> {
                String json = c.getAttributesJson() == null ? "" : c.getAttributesJson();
                yield json;
            }
            case "name" -> c.getName() == null ? "" : c.getName();
            case "phone", "mobile" -> c.getMobileE164() == null ? "" : c.getMobileE164();
            default -> c.getAttributesJson() == null ? "" : c.getAttributesJson();
        };
        return switch (op) {
            case "NE", "NEQ" -> !actual.equalsIgnoreCase(expected) && !actual.contains(expected);
            case "CONTAINS" -> actual.toLowerCase(Locale.ROOT).contains(expected.toLowerCase(Locale.ROOT));
            case "EQ", "EQUALS" -> actual.equalsIgnoreCase(expected)
                    || actual.toLowerCase(Locale.ROOT).contains("\"" + field + "\":\"" + expected.toLowerCase(Locale.ROOT) + "\"")
                    || actual.toLowerCase(Locale.ROOT).contains(expected.toLowerCase(Locale.ROOT));
            default -> actual.toLowerCase(Locale.ROOT).contains(expected.toLowerCase(Locale.ROOT));
        };
    }
}
