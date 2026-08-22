package com.whatsflow.customer.service;

import com.whatsflow.config.WhatsFlowProperties;
import com.whatsflow.customer.domain.Customer;
import com.whatsflow.customer.domain.CustomerMarketingEligibilityHistory;
import com.whatsflow.customer.domain.MarketingEligibility;
import com.whatsflow.customer.repository.CustomerMarketingEligibilityHistoryRepository;
import com.whatsflow.customer.repository.CustomerRepository;
import com.whatsflow.exception.NotFoundException;
import com.whatsflow.message.domain.Message;
import com.whatsflow.message.repository.MessageRepository;
import com.whatsflow.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class MarketingEligibilityService {

    private static final Logger log = LoggerFactory.getLogger(MarketingEligibilityService.class);

    private final CustomerRepository customers;
    private final CustomerMarketingEligibilityHistoryRepository history;
    private final MessageRepository messages;
    private final WhatsFlowProperties props;

    public MarketingEligibilityService(CustomerRepository customers,
                                       CustomerMarketingEligibilityHistoryRepository history,
                                       MessageRepository messages,
                                       WhatsFlowProperties props) {
        this.customers = customers;
        this.history = history;
        this.messages = messages;
        this.props = props;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> snapshot(UUID customerId) {
        UUID tenantId = TenantContext.requireTenantId();
        Customer c = require(tenantId, customerId);
        return snapshot(c);
    }

    public Map<String, Object> snapshot(Customer c) {
        String status = currentStatus(c);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("customerId", c.getId());
        out.put("name", c.getName());
        out.put("mobileE164", c.getMobileE164());
        out.put("optedIn", c.isOptedIn());
        out.put("status", status);
        out.put("marketingEligibility", status);
        out.put("engaged", MarketingEligibility.ELIGIBLE.equals(status) && c.getLastEngagementAt() != null);
        out.put("lastEngagementAt", c.getLastEngagementAt());
        out.put("lastMarketingSentAt", c.getLastMarketingSentAt());
        out.put("lastMarketingReplyAt", c.getLastMarketingReplyAt());
        out.put("marketing131049Count", c.getMarketing131049Count() == null ? 0 : c.getMarketing131049Count());
        out.put("lastRestrictedAt", c.getLastRestrictedAt());
        out.put("lastRestrictedReason", c.getLastRestrictedReason());
        out.put("lastRestrictedErrorCode", c.getLastRestrictedErrorCode());
        out.put("nextEligibilityCheckAt", c.getNextEligibilityCheckAt());
        out.put("metaDisclaimer", MarketingEligibility.META_DISCLAIMER);
        out.put("recentlyEngaged", isRecentlyEngaged(c));
        if (MarketingEligibility.TEMPORARILY_BLOCKED.equals(status)) {
            out.put("reason", firstNonBlank(c.getLastRestrictedReason(), "Meta Marketing restriction"));
            out.put("error", firstNonBlank(c.getLastRestrictedErrorCode(), "131049"));
        }
        if (isRecentlyEngaged(c) && MarketingEligibility.ELIGIBLE.equals(status)) {
            out.put("engagementNote", "Customer recently engaged. Eligibility is Relayvo's send decision — Meta remains the final delivery authority.");
        }
        return out;
    }

    public Map<String, Object> evaluate(Customer customer) {
        Map<String, Object> decision = new LinkedHashMap<>();
        String status = currentStatus(customer);
        decision.put("status", status);
        decision.put("customerId", customer.getId());
        decision.put("name", customer.getName());
        decision.put("mobile", customer.getMobileE164());
        decision.put("optedIn", customer.isOptedIn());
        decision.put("metaDisclaimer", MarketingEligibility.META_DISCLAIMER);

        if (!customer.isOptedIn() || MarketingEligibility.OPTED_OUT.equals(status)) {
            decision.put("action", MarketingEligibility.ACTION_SKIP);
            decision.put("skipReason", "OPTED_OUT");
            decision.put("errorCode", "OPTED_OUT");
            return decision;
        }
        if (customer.isBlacklisted()) {
            decision.put("action", MarketingEligibility.ACTION_SKIP);
            decision.put("skipReason", "BLACKLISTED");
            decision.put("errorCode", "BLACKLISTED");
            return decision;
        }
        if (MarketingEligibility.TEMPORARILY_BLOCKED.equals(status)) {
            decision.put("action", MarketingEligibility.ACTION_SKIP);
            decision.put("skipReason", "TEMPORARILY_BLOCKED");
            decision.put("errorCode", firstNonBlank(customer.getLastRestrictedErrorCode(), "131049"));
            decision.put("reason", "Meta Marketing restriction");
            return decision;
        }
        if (MarketingEligibility.WAITING_FOR_ENGAGEMENT.equals(status)
                && "SKIP".equalsIgnoreCase(waitingPolicy())) {
            decision.put("action", MarketingEligibility.ACTION_SKIP);
            decision.put("skipReason", "WAITING_FOR_ENGAGEMENT");
            decision.put("errorCode", "WAITING_FOR_ENGAGEMENT");
            decision.put("reason", "Waiting for customer engagement — risk policy SKIP");
            return decision;
        }
        decision.put("action", MarketingEligibility.ACTION_SEND);
        if (MarketingEligibility.WAITING_FOR_ENGAGEMENT.equals(status)) {
            decision.put("riskPolicy", waitingPolicy());
            decision.put("reason", "Waiting for engagement — one marketing attempt allowed; Meta may still return 131049");
        }
        return decision;
    }

    @Transactional
    public Map<String, Object> check(UUID customerId) {
        UUID tenantId = TenantContext.requireTenantId();
        Customer c = require(tenantId, customerId);
        if (!c.isOptedIn()) {
            transition(c, MarketingEligibility.OPTED_OUT, "Consent withdrawn", "relayvo", null, null, null);
            return snapshot(c);
        }
        if (isRecentlyEngaged(c)) {
            transition(c, MarketingEligibility.ELIGIBLE, "Customer recently engaged", "relayvo", null, null, null);
            return snapshot(c);
        }
        if (MarketingEligibility.TEMPORARILY_BLOCKED.equals(currentStatus(c))) {
            Instant next = c.getNextEligibilityCheckAt();
            if (next != null && Instant.now().isBefore(next)) {
                return snapshot(c);
            }
            transition(c, MarketingEligibility.WAITING_FOR_ENGAGEMENT,
                    "Cooldown elapsed — re-evaluate only. " + MarketingEligibility.META_DISCLAIMER,
                    "relayvo", null, null, null);
            return snapshot(c);
        }
        if (!StringUtils.hasText(c.getMarketingEligibility())) {
            transition(c, MarketingEligibility.WAITING_FOR_ENGAGEMENT, "Initialized", "relayvo", null, null, null);
        }
        return snapshot(c);
    }

    @Transactional
    public void onInboundReply(Customer customer, UUID campaignId, UUID messageId) {
        Instant now = Instant.now();
        customer.setLastEngagementAt(now);
        customer.setLastMarketingReplyAt(now);
        transition(customer, MarketingEligibility.ELIGIBLE,
                "Customer recently engaged", "meta", null, campaignId, messageId);
    }

    @Transactional
    public void onMarketingSent(Customer customer) {
        customer.setLastMarketingSentAt(Instant.now());
        customers.save(customer);
    }

    @Transactional
    public void onMarketing131049(Customer customer, UUID campaignId, UUID messageId, String errorJson) {
        Instant now = Instant.now();
        int count = customer.getMarketing131049Count() == null ? 0 : customer.getMarketing131049Count();
        customer.setMarketing131049Count(count + 1);
        customer.setLastRestrictedAt(now);
        customer.setLastRestrictedErrorCode("131049");
        customer.setLastRestrictedReason("Meta Marketing restriction");
        int hours = Math.max(1, props.getMarketing().getReevaluationHours());
        customer.setNextEligibilityCheckAt(now.plus(hours, ChronoUnit.HOURS));
        String meta = errorJson == null ? "" : errorJson;
        transition(customer, MarketingEligibility.TEMPORARILY_BLOCKED,
                "Meta 131049 — do not retry. " + MarketingEligibility.META_DISCLAIMER,
                "meta", "131049", campaignId, messageId,
                "{\"errors\":" + (meta.isBlank() ? "[]" : jsonSnippet(meta)) + "}");
        log.info("MARKETING_ELIGIBILITY customer={} event=TEMPORARILY_BLOCKED code=131049 count={}",
                customer.getId(), customer.getMarketing131049Count());
    }

    @Transactional
    public void onOptedInChanged(Customer customer, boolean optedIn) {
        if (!optedIn) {
            transition(customer, MarketingEligibility.OPTED_OUT, "Customer opted out", "relayvo", null, null, null);
        } else if (MarketingEligibility.OPTED_OUT.equals(currentStatus(customer))) {
            String next = isRecentlyEngaged(customer) ? MarketingEligibility.ELIGIBLE
                    : MarketingEligibility.WAITING_FOR_ENGAGEMENT;
            transition(customer, next, "Customer opted in", "relayvo", null, null, null);
        }
    }

    @Transactional
    public void bootstrapFromMessages(Customer customer) {
        if (!customer.isOptedIn()) {
            transition(customer, MarketingEligibility.OPTED_OUT, "Opted out", "relayvo", null, null, null);
            return;
        }
        UUID tenantId = customer.getTenantId();
        List<Message> inbound = messages.findByTenantIdAndCustomerIdAndDirectionAndDeletedFalseOrderByCreatedDateDesc(
                tenantId, customer.getId(), "IN", PageRequest.of(0, 8)).getContent();
        List<Message> outbound = messages.findByTenantIdAndCustomerIdAndDirectionAndDeletedFalseOrderByCreatedDateDesc(
                tenantId, customer.getId(), "OUT", PageRequest.of(0, 12)).getContent();
        Instant lastIn = inbound.stream()
                .map(m -> m.getSentAt() != null ? m.getSentAt() : m.getCreatedDate())
                .filter(Objects::nonNull)
                .findFirst().orElse(null);
        Instant lastOut = outbound.stream()
                .map(m -> m.getSentAt() != null ? m.getSentAt() : m.getCreatedDate())
                .filter(Objects::nonNull)
                .findFirst().orElse(null);
        if (lastIn != null) {
            customer.setLastEngagementAt(lastIn);
            customer.setLastMarketingReplyAt(lastIn);
        }
        if (lastOut != null) {
            customer.setLastMarketingSentAt(lastOut);
        }
        Message failed131049 = outbound.stream()
                .filter(m -> "FAILED".equalsIgnoreCase(m.getDeliveryStatus()))
                .filter(m -> Objects.toString(m.getMetaErrorsJson(), "").contains("131049"))
                .findFirst().orElse(null);
        boolean inboundAfterFail = failed131049 != null && lastIn != null
                && failed131049.getCreatedDate() != null
                && lastIn.isAfter(failed131049.getCreatedDate());
        if (failed131049 != null && !inboundAfterFail) {
            customer.setLastRestrictedAt(failed131049.getFailedAt() != null
                    ? failed131049.getFailedAt() : failed131049.getCreatedDate());
            customer.setLastRestrictedErrorCode("131049");
            customer.setLastRestrictedReason("Meta Marketing restriction");
            if (customer.getMarketing131049Count() == null || customer.getMarketing131049Count() < 1) {
                customer.setMarketing131049Count(1);
            }
            int hours = Math.max(1, props.getMarketing().getReevaluationHours());
            Instant restricted = customer.getLastRestrictedAt() != null ? customer.getLastRestrictedAt() : Instant.now();
            customer.setNextEligibilityCheckAt(restricted.plus(hours, ChronoUnit.HOURS));
            transition(customer, MarketingEligibility.TEMPORARILY_BLOCKED,
                    "Existing Meta 131049 on file — do not retry",
                    "meta", "131049", failed131049.getCampaignId(), failed131049.getId());
            return;
        }
        if (isRecentlyEngaged(customer)) {
            transition(customer, MarketingEligibility.ELIGIBLE, "Recent inbound engagement", "relayvo", null, null, null);
        } else {
            transition(customer, MarketingEligibility.WAITING_FOR_ENGAGEMENT, "No recent inbound engagement",
                    "relayvo", null, null, null);
        }
    }

    @Transactional(readOnly = true)
    public List<CustomerMarketingEligibilityHistory> history(UUID customerId) {
        UUID tenantId = TenantContext.requireTenantId();
        require(tenantId, customerId);
        return history.findByTenantIdAndCustomerIdAndDeletedFalseOrderByCreatedDateDesc(tenantId, customerId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> tenantSummary() {
        UUID tenantId = TenantContext.requireTenantId();
        List<Customer> all = customers.findByTenantIdAndDeletedFalse(tenantId, PageRequest.of(0, 5000)).getContent();
        long eligible = 0, waiting = 0, blocked = 0, opted = 0, throttle = 0;
        for (Customer c : all) {
            String st = currentStatus(c);
            switch (st) {
                case MarketingEligibility.ELIGIBLE -> eligible++;
                case MarketingEligibility.WAITING_FOR_ENGAGEMENT -> waiting++;
                case MarketingEligibility.TEMPORARILY_BLOCKED -> blocked++;
                case MarketingEligibility.OPTED_OUT -> opted++;
                default -> waiting++;
            }
            throttle += Math.max(0, c.getMarketing131049Count() == null ? 0 : c.getMarketing131049Count());
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("eligible", eligible);
        out.put("waiting", waiting);
        out.put("temporarilyBlocked", blocked);
        out.put("optedOut", opted);
        out.put("total", all.size());
        out.put("count131049", throttle);
        out.put("rate131049", all.isEmpty() ? 0.0 : (double) throttle / all.size());
        out.put("metaDisclaimer", MarketingEligibility.META_DISCLAIMER);
        return out;
    }

    public List<Map<String, Object>> previewAudience(List<Customer> audience) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Customer c : audience) {
            Map<String, Object> row = evaluate(c);
            row.put("willSend", MarketingEligibility.ACTION_SEND.equals(row.get("action")));
            rows.add(row);
        }
        return rows;
    }

    private void transition(Customer customer, String newStatus, String reason, String provider,
                            String errorCode, UUID campaignId, UUID messageId) {
        transition(customer, newStatus, reason, provider, errorCode, campaignId, messageId, null);
    }

    private void transition(Customer customer, String newStatus, String reason, String provider,
                            String errorCode, UUID campaignId, UUID messageId, String metadataJson) {
        String previous = currentStatus(customer);
        String normalized = MarketingEligibility.normalize(newStatus, customer.isOptedIn());
        if (!customer.isOptedIn()) {
            normalized = MarketingEligibility.OPTED_OUT;
        }
        if (normalized.equals(previous) && customer.getId() != null
                && StringUtils.hasText(customer.getMarketingEligibility())) {
            customers.save(customer);
            return;
        }
        customer.setMarketingEligibility(normalized);
        customers.save(customer);
        CustomerMarketingEligibilityHistory row = new CustomerMarketingEligibilityHistory();
        row.setTenantId(customer.getTenantId());
        row.setCustomerId(customer.getId());
        row.setPreviousStatus(previous);
        row.setNewStatus(normalized);
        row.setReason(reason);
        row.setProvider(provider);
        row.setProviderErrorCode(errorCode);
        row.setCampaignId(campaignId);
        row.setMessageId(messageId);
        row.setMetadataJson(metadataJson);
        history.save(row);
        log.info("MARKETING_ELIGIBILITY customer={} {} -> {} reason={}",
                customer.getId(), previous, normalized, reason);
    }

    private String currentStatus(Customer c) {
        return MarketingEligibility.normalize(c.getMarketingEligibility(), c.isOptedIn());
    }

    private boolean isRecentlyEngaged(Customer c) {
        Instant since = Instant.now().minus(24, ChronoUnit.HOURS);
        if (c.getLastEngagementAt() != null && c.getLastEngagementAt().isAfter(since)) {
            return true;
        }
        if (c.getLastMarketingReplyAt() != null && c.getLastMarketingReplyAt().isAfter(since)) {
            return true;
        }
        return messages.findByTenantIdAndCustomerIdAndDirectionAndDeletedFalseOrderByCreatedDateDesc(
                        c.getTenantId(), c.getId(), "IN", PageRequest.of(0, 3))
                .getContent().stream()
                .anyMatch(m -> {
                    Instant t = m.getSentAt() != null ? m.getSentAt() : m.getCreatedDate();
                    return t != null && t.isAfter(since);
                });
    }

    private String waitingPolicy() {
        String p = props.getMarketing() == null ? "ATTEMPT_ONCE" : props.getMarketing().getWaitingRiskPolicy();
        return p == null || p.isBlank() ? "ATTEMPT_ONCE" : p;
    }

    private Customer require(UUID tenantId, UUID customerId) {
        return customers.findByIdAndTenantIdAndDeletedFalse(customerId, tenantId)
                .orElseThrow(() -> new NotFoundException("Customer not found"));
    }

    private static String firstNonBlank(String a, String b) {
        return StringUtils.hasText(a) ? a : b;
    }

    private static String jsonSnippet(String raw) {
        String trimmed = raw.replace("\n", " ");
        if (trimmed.length() > 800) {
            trimmed = trimmed.substring(0, 800);
        }
        return "\"" + trimmed.replace("\"", "'") + "\"";
    }
}
