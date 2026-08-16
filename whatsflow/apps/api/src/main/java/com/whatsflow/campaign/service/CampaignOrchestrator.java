package com.whatsflow.campaign.service;

import com.whatsflow.campaign.domain.Campaign;
import com.whatsflow.campaign.domain.CampaignRecipient;
import com.whatsflow.campaign.dto.CampaignRequest;
import com.whatsflow.campaign.repository.CampaignRecipientRepository;
import com.whatsflow.campaign.repository.CampaignRepository;
import com.whatsflow.common.domain.OutboxEvent;
import com.whatsflow.common.domain.OutboxEventRepository;
import com.whatsflow.config.WhatsAppProperties;
import com.whatsflow.conversation.domain.Conversation;
import com.whatsflow.conversation.repository.ConversationRepository;
import com.whatsflow.crm.domain.Lead;
import com.whatsflow.crm.repository.LeadRepository;
import com.whatsflow.crm.service.CustomerTimelineService;
import com.whatsflow.customer.domain.Customer;
import com.whatsflow.customer.repository.CustomerRepository;
import com.whatsflow.exception.BusinessException;
import com.whatsflow.exception.ErrorCode;
import com.whatsflow.exception.NotFoundException;
import com.whatsflow.message.domain.Message;
import com.whatsflow.message.domain.MessageStatusHistory;
import com.whatsflow.message.repository.MessageRepository;
import com.whatsflow.message.repository.MessageStatusHistoryRepository;
import com.whatsflow.tenant.TenantContext;
import com.whatsflow.whatsapp.spi.WhatsAppProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Campaign lifecycle orchestrator used by Demo Control and CAM-* automated tests.
 */
@Service
public class CampaignOrchestrator {

    private final CampaignRepository campaigns;
    private final CampaignRecipientRepository recipients;
    private final CustomerRepository customers;
    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final MessageStatusHistoryRepository statusHistory;
    private final LeadRepository leads;
    private final CustomerTimelineService timeline;
    private final OutboxEventRepository outbox;
    private final WhatsAppProvider provider;
    private final WhatsAppProperties whatsApp;
    private final CampaignService campaignService;

    /** Idempotency keys: tenantId|key -> campaignId */
    private final Map<String, UUID> launchKeys = new ConcurrentHashMap<>();
    /** Recurring cron storage for tests/demo (in-memory + campaign.recurringCron) */
    private final Map<UUID, String> recurring = new ConcurrentHashMap<>();
    /** A/B variant assignment customerId -> A|B */
    private final Map<UUID, String> abAssignments = new ConcurrentHashMap<>();
    /** Revenue ledger leadId -> amount */
    private final Map<UUID, Double> revenue = new ConcurrentHashMap<>();

    public CampaignOrchestrator(CampaignRepository campaigns, CampaignRecipientRepository recipients,
                                CustomerRepository customers, ConversationRepository conversations,
                                MessageRepository messages, MessageStatusHistoryRepository statusHistory,
                                LeadRepository leads, CustomerTimelineService timeline,
                                OutboxEventRepository outbox, WhatsAppProvider provider,
                                WhatsAppProperties whatsApp, CampaignService campaignService) {
        this.campaigns = campaigns;
        this.recipients = recipients;
        this.customers = customers;
        this.conversations = conversations;
        this.messages = messages;
        this.statusHistory = statusHistory;
        this.leads = leads;
        this.timeline = timeline;
        this.outbox = outbox;
        this.provider = provider;
        this.whatsApp = whatsApp;
        this.campaignService = campaignService;
    }

    @Transactional
    public Campaign create(CampaignRequest req) {
        validateCreate(req);
        Campaign c = campaignService.create(req);
        audit(c.getTenantId(), "CAMPAIGN_CREATED", c.getId(), "Created " + c.getName());
        return c;
    }

    @Transactional(readOnly = true)
    public Campaign get(UUID id) {
        return require(id);
    }

    @Transactional
    public Campaign update(UUID id, CampaignRequest req) {
        validateCreate(req);
        Campaign c = require(id);
        if (!"DRAFT".equals(c.getStatus()) && !"PAUSED".equals(c.getStatus())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "Only DRAFT/PAUSED campaigns can be updated");
        }
        c.setName(req.name());
        c.setTemplateName(req.templateName());
        c.setLanguage(req.language() == null ? "en" : req.language());
        c.setPromoCode(req.promoCode());
        campaigns.save(c);
        audit(c.getTenantId(), "CAMPAIGN_UPDATED", c.getId(), "Updated " + c.getName());
        return c;
    }

    public void validateCreate(CampaignRequest req) {
        if (!StringUtils.hasText(req.name())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Campaign name is required");
        }
        if (!StringUtils.hasText(req.templateName())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Template name is required");
        }
        if (req.templateName().contains(" ")) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Template name must not contain spaces");
        }
    }

    public void validateTemplateVariables(String templateBody, Map<String, String> vars) {
        if (templateBody == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Template body required");
        }
        for (String key : List.of("1", "2")) {
            if (templateBody.contains("{{" + key + "}}") && !StringUtils.hasText(vars.get(key))) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Missing template variable {{" + key + "}}");
            }
        }
    }

    @Transactional(readOnly = true)
    public List<Customer> selectAudience(UUID campaignId, boolean excludeOptOut, boolean excludeBlacklist,
                                         String segmentTag) {
        UUID tenantId = TenantContext.requireTenantId();
        require(campaignId);
        return customers.findByTenantIdAndDeletedFalse(tenantId, PageRequest.of(0, 5000))
                .getContent().stream()
                .filter(c -> !excludeOptOut || c.isOptedIn())
                .filter(c -> !excludeBlacklist || !c.isBlacklisted())
                .filter(c -> segmentTag == null || segmentTag.isBlank()
                        || (c.getAttributesJson() != null && c.getAttributesJson().contains(segmentTag)))
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public void assertNoDuplicateAudience(UUID campaignId, List<Customer> audience) {
        Set<String> phones = new HashSet<>();
        for (Customer c : audience) {
            String p = normalizePhone(c.getMobileE164());
            if (!phones.add(p)) {
                throw new BusinessException(ErrorCode.CONFLICT, "Duplicate audience phone: " + p);
            }
        }
        List<CampaignRecipient> existing = recipients.findByTenantIdAndCampaignIdAndDeletedFalse(
                TenantContext.requireTenantId(), campaignId);
        Set<UUID> already = existing.stream().map(CampaignRecipient::getCustomerId).collect(Collectors.toSet());
        for (Customer c : audience) {
            if (already.contains(c.getId())) {
                throw new BusinessException(ErrorCode.CONFLICT, "Customer already in campaign audience: " + c.getMobileE164());
            }
        }
    }

    @Transactional(readOnly = true)
    public Map<String, Object> preview(UUID campaignId, List<Customer> audience) {
        Campaign c = require(campaignId);
        return Map.of(
                "campaignId", c.getId(),
                "name", c.getName(),
                "templateName", Objects.toString(c.getTemplateName(), ""),
                "promoCode", Objects.toString(c.getPromoCode(), ""),
                "audienceSize", audience.size(),
                "sample", audience.stream().limit(3).map(Customer::getMobileE164).toList()
        );
    }

    @Transactional
    public Map<String, Object> launchImmediate(UUID campaignId, List<Customer> audience, String idempotencyKey,
                                               boolean abTest) {
        UUID tenantId = TenantContext.requireTenantId();
        Campaign c = require(campaignId);
        if ("CANCELLED".equals(c.getStatus())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "Cannot launch cancelled campaign");
        }
        if (StringUtils.hasText(idempotencyKey)) {
            String key = tenantId + "|" + idempotencyKey;
            UUID existing = launchKeys.putIfAbsent(key, campaignId);
            if (existing != null) {
                return Map.of("status", "IDEMPOTENT_REPLAY", "campaignId", campaignId, "message", "Launch already processed");
            }
        }
        if (!"RUNNING".equals(c.getStatus()) && !"SCHEDULED".equals(c.getStatus()) && !"DRAFT".equals(c.getStatus())
                && !"PAUSED".equals(c.getStatus())) {
            // allow DRAFT/SCHEDULED/PAUSED → RUNNING
        }
        c.setStatus("RUNNING");
        campaigns.save(c);
        audit(tenantId, "CAMPAIGN_LAUNCHED", c.getId(), "Immediate launch to " + audience.size() + " recipients");

        int sent = 0;
        List<Map<String, Object>> results = new ArrayList<>();
        for (Customer customer : audience) {
            if (abTest) {
                abAssignments.put(customer.getId(), customer.getId().getLeastSignificantBits() % 2 == 0 ? "A" : "B");
            }
            Map<String, Object> r = sendToCustomer(c, customer);
            results.add(r);
            sent++;
        }
        outbox(tenantId, "Campaign", c.getId(), "CAMPAIGN_LAUNCHED",
                "{\"recipients\":" + sent + "}");
        return Map.of("status", "RUNNING", "sent", sent, "results", results, "provider", provider.id());
    }

    @Transactional
    public Campaign schedule(UUID id, Instant when) {
        Campaign c = campaignService.schedule(id, when);
        audit(c.getTenantId(), "CAMPAIGN_SCHEDULED", c.getId(), "Scheduled at " + when);
        return c;
    }

    @Transactional
    public Campaign scheduleRecurring(UUID id, String cron) {
        if (!StringUtils.hasText(cron)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Cron expression required");
        }
        Campaign c = require(id);
        c.setRecurringCron(cron);
        c.setStatus("SCHEDULED");
        campaigns.save(c);
        recurring.put(id, cron);
        audit(c.getTenantId(), "CAMPAIGN_RECURRING", c.getId(), "Recurring " + cron);
        return c;
    }

    @Transactional
    public Map<String, Object> sendToCustomer(Campaign campaign, Customer customer) {
        UUID tenantId = campaign.getTenantId();
        Conversation conv = conversations.findByTenantIdAndCustomerIdAndDeletedFalse(tenantId, customer.getId())
                .orElseGet(() -> {
                    Conversation x = new Conversation();
                    x.setTenantId(tenantId);
                    x.setCustomerId(customer.getId());
                    x.setStatus("OPEN");
                    return conversations.save(x);
                });

        Message msg = new Message();
        msg.setTenantId(tenantId);
        msg.setConversationId(conv.getId());
        msg.setCustomerId(customer.getId());
        msg.setCampaignId(campaign.getId());
        msg.setDirection("OUT");
        msg.setType("template");
        msg.setTemplateName(campaign.getTemplateName());
        msg.setBody(campaign.getName() + " / " + campaign.getPromoCode());
        msg.setDeliveryStatus("QUEUED");
        messages.save(msg);
        history(tenantId, msg, null, "QUEUED", null);

        CampaignRecipient recipient = new CampaignRecipient();
        recipient.setTenantId(tenantId);
        recipient.setCampaignId(campaign.getId());
        recipient.setCustomerId(customer.getId());
        recipient.setPhoneNumber(customer.getMobileE164());
        recipient.setMessageId(msg.getId());
        recipient.setStatus("QUEUED");
        recipients.save(recipient);

        Map<String, Object> meta = provider.sendTemplate(
                whatsApp.getPhoneNumberId(), whatsApp.getAccessToken(),
                normalizePhone(customer.getMobileE164()),
                campaign.getTemplateName(),
                campaign.getLanguage() == null ? "en" : campaign.getLanguage(),
                List.of(Objects.toString(customer.getName(), "Customer"),
                        Objects.toString(campaign.getPromoCode(), "PROMO")));
        String wamid = extractId(meta);
        msg.setWaMessageId(wamid);
        msg.setDeliveryStatus("SENT");
        msg.setSentAt(Instant.now());
        messages.save(msg);
        history(tenantId, msg, "QUEUED", "SENT", wamid);

        recipient.setWaMessageId(wamid);
        recipient.setStatus("SENT");
        recipients.save(recipient);

        conv.setLastMessagePreview("Campaign: " + campaign.getName());
        conversations.save(conv);
        timeline.record(tenantId, customer.getId(), "MESSAGE_SENT", msg.getId(),
                "Campaign message SENT " + wamid);

        return Map.of("customerId", customer.getId(), "messageId", msg.getId(), "metaMessageId", wamid,
                "status", "SENT", "variant", abAssignments.getOrDefault(customer.getId(), "N/A"));
    }

    @Transactional
    public void applyStatusWebhook(String waMessageId, String status) {
        messages.findByWaMessageId(waMessageId).ifPresent(m -> {
            String old = m.getDeliveryStatus();
            String normalized = status.toUpperCase(Locale.ROOT);
            if (normalized.equalsIgnoreCase(old)) return;
            m.setDeliveryStatus(normalized);
            Instant now = Instant.now();
            if ("DELIVERED".equals(normalized)) m.setDeliveredAt(now);
            if ("READ".equals(normalized)) m.setReadAt(now);
            if ("FAILED".equals(normalized)) m.setFailedAt(now);
            messages.save(m);
            history(m.getTenantId(), m, old, normalized, waMessageId);
            recipients.findByTenantIdAndWaMessageIdAndDeletedFalse(m.getTenantId(), waMessageId).ifPresent(r -> {
                r.setStatus(normalized);
                recipients.save(r);
            });
            if (m.getCustomerId() != null) {
                timeline.record(m.getTenantId(), m.getCustomerId(), "MESSAGE_" + normalized, m.getId(),
                        "Status " + normalized);
            }
        });
    }

    @Transactional
    public Map<String, Object> processInboundReply(UUID tenantId, Customer customer, String text, String wamid) {
        if (wamid != null && messages.findByWaMessageId(wamid).isPresent()) {
            return Map.of("status", "DUPLICATE_IGNORED", "waMessageId", wamid);
        }
        Conversation conv = conversations.findByTenantIdAndCustomerIdAndDeletedFalse(tenantId, customer.getId())
                .orElseGet(() -> {
                    Conversation c = new Conversation();
                    c.setTenantId(tenantId);
                    c.setCustomerId(customer.getId());
                    c.setStatus("OPEN");
                    return conversations.save(c);
                });
        Message inbound = new Message();
        inbound.setTenantId(tenantId);
        inbound.setConversationId(conv.getId());
        inbound.setCustomerId(customer.getId());
        inbound.setDirection("IN");
        inbound.setType("text");
        inbound.setBody(text);
        inbound.setWaMessageId(wamid == null ? "wamid.in." + UUID.randomUUID() : wamid);
        inbound.setDeliveryStatus("RECEIVED");
        messages.save(inbound);

        recipients.findFirstByTenantIdAndCustomerIdAndDeletedFalseOrderByCreatedDateDesc(tenantId, customer.getId())
                .ifPresent(r -> {
                    r.setReplyReceived(true);
                    r.setRepliedAt(Instant.now());
                    recipients.save(r);
                    inbound.setCampaignId(r.getCampaignId());
                    messages.save(inbound);
                });

        conv.setLastMessagePreview(text);
        conv.setLastCustomerMessageAt(Instant.now());
        conv.setUnreadCount(conv.getUnreadCount() + 1);
        conversations.save(conv);
        timeline.record(tenantId, customer.getId(), "CUSTOMER_REPLIED", inbound.getId(), text);

        String intent = detectIntent(text);
        Map<String, Object> automation = applyAutomation(tenantId, customer, conv, intent, inbound.getCampaignId());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "PROCESSED");
        out.put("intent", intent);
        out.put("automation", automation);
        out.put("messageId", inbound.getId());
        return out;
    }

    @Transactional
    public Map<String, Object> applyAutomation(UUID tenantId, Customer customer, Conversation conv, String intent) {
        return applyAutomation(tenantId, customer, conv, intent, null);
    }

    @Transactional
    public Map<String, Object> applyAutomation(UUID tenantId, Customer customer, Conversation conv, String intent,
                                               UUID campaignId) {
        return switch (intent) {
            case "YES", "INTERESTED" -> {
                Lead lead = upsertLead(tenantId, customer, conv, "INTERESTED", 85, campaignId);
                tag(customer, "HOT_LEAD");
                tag(customer, "PROMO_INTERESTED");
                timeline.record(tenantId, customer.getId(), "AUTOMATION_YES", lead.getId(), "YES/INTERESTED automation");
                yield Map.of("action", "LEAD_INTERESTED", "leadId", lead.getId(), "score", 85);
            }
            case "INFORMATION" -> {
                Lead lead = upsertLead(tenantId, customer, conv, "CONTACTED", 40, campaignId);
                tag(customer, "INFO_REQUEST");
                timeline.record(tenantId, customer.getId(), "AUTOMATION_INFO", lead.getId(), "Information request");
                yield Map.of("action", "SEND_INFO", "leadId", lead.getId());
            }
            case "NOT_INTERESTED" -> {
                Lead lead = upsertLead(tenantId, customer, conv, "LOST", 10, campaignId);
                tag(customer, "NOT_INTERESTED");
                timeline.record(tenantId, customer.getId(), "AUTOMATION_NOT_INTERESTED", lead.getId(), "Opted out of offer");
                yield Map.of("action", "MARK_LOST", "leadId", lead.getId());
            }
            case "NO_REPLY" -> {
                timeline.record(tenantId, customer.getId(), "AUTOMATION_FOLLOW_UP", null, "No-reply follow-up queued");
                outbox(tenantId, "Customer", customer.getId(), "NO_REPLY_FOLLOW_UP", "{}");
                yield Map.of("action", "FOLLOW_UP_QUEUED");
            }
            case "ESCALATE" -> {
                Lead lead = upsertLead(tenantId, customer, conv, "QUALIFIED", 70, campaignId);
                if (conv != null) {
                    conv.setStatus("PENDING");
                    conversations.save(conv);
                }
                timeline.record(tenantId, customer.getId(), "HUMAN_ESCALATION", lead.getId(), "Escalated to agent");
                yield Map.of("action", "ESCALATE_HUMAN", "leadId", lead.getId());
            }
            default -> Map.of("action", "NONE");
        };
    }

    public String detectIntent(String text) {
        String t = text == null ? "" : text.trim().toUpperCase(Locale.ROOT);
        if (t.equals("YES") || t.contains("INTERESTED") || t.contains("BOOK")) return "YES";
        if (t.contains("NOT INTERESTED") || t.contains("STOP") || t.equals("NO")) return "NOT_INTERESTED";
        if (t.contains("INFO") || t.contains("DETAIL") || t.contains("MORE")) return "INFORMATION";
        if (t.contains("AGENT") || t.contains("HUMAN") || t.contains("CALL ME")) return "ESCALATE";
        if (t.equals("NO_REPLY")) return "NO_REPLY";
        return "INFORMATION";
    }

    @Transactional
    public Lead convertLead(UUID leadId, double amountInr) {
        Lead lead = leads.findById(leadId).orElseThrow(() -> new NotFoundException("Lead not found"));
        lead.setStatus("CONVERTED");
        lead.setScore(Math.max(lead.getScore(), 95));
        leads.save(lead);
        revenue.put(leadId, amountInr);
        timeline.record(lead.getTenantId(), lead.getCustomerId(), "LEAD_CONVERTED", leadId,
                "Converted revenue " + amountInr);
        outbox(lead.getTenantId(), "Lead", leadId, "LEAD_CONVERTED", "{\"amount\":" + amountInr + "}");
        return lead;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> campaignAnalytics(UUID campaignId) {
        UUID tenantId = TenantContext.requireTenantId();
        require(campaignId);
        List<CampaignRecipient> list = recipients.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, campaignId);
        long sent = list.stream().filter(r -> List.of("SENT", "DELIVERED", "READ").contains(r.getStatus())).count();
        long delivered = list.stream().filter(r -> List.of("DELIVERED", "READ").contains(r.getStatus())).count();
        long read = list.stream().filter(r -> "READ".equals(r.getStatus())).count();
        long failed = list.stream().filter(r -> "FAILED".equals(r.getStatus())).count();
        long replies = list.stream().filter(CampaignRecipient::isReplyReceived).count();
        return Map.of(
                "campaignId", campaignId,
                "recipients", list.size(),
                "sent", sent,
                "delivered", delivered,
                "read", read,
                "failed", failed,
                "replies", replies,
                "abAssignments", abAssignments.size()
        );
    }

    @Transactional(readOnly = true)
    public Map<String, Object> customer360(UUID customerId) {
        UUID tenantId = TenantContext.requireTenantId();
        Customer c = customers.findByIdAndTenantIdAndDeletedFalse(customerId, tenantId)
                .orElseThrow(() -> new NotFoundException("Customer not found"));
        var tl = timeline.list(tenantId, customerId);
        var lead = leads.findByTenantIdAndCustomerIdAndDeletedFalse(tenantId, customerId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("customer", c);
        out.put("timeline", tl);
        out.put("lead", lead.orElse(null));
        out.put("revenue", lead.map(l -> revenue.getOrDefault(l.getId(), 0.0)).orElse(0.0));
        return out;
    }

    public Map<String, String> recurringJobs() {
        Map<String, String> m = new LinkedHashMap<>();
        recurring.forEach((k, v) -> m.put(k.toString(), v));
        return m;
    }

    public double totalRevenue() {
        return revenue.values().stream().mapToDouble(Double::doubleValue).sum();
    }

    private Lead upsertLead(UUID tenantId, Customer customer, Conversation conv, String status, int score,
                            UUID campaignId) {
        Lead lead = leads.findByTenantIdAndCustomerIdAndDeletedFalse(tenantId, customer.getId())
                .orElseGet(() -> {
                    Lead l = new Lead();
                    l.setTenantId(tenantId);
                    l.setCustomerId(customer.getId());
                    l.setSource("CAMPAIGN");
                    return l;
                });
        if (conv != null) lead.setConversationId(conv.getId());
        if (campaignId != null) lead.setCampaignId(campaignId);
        lead.setStatus(status);
        lead.setScore(score);
        return leads.save(lead);
    }

    private void tag(Customer customer, String tag) {
        String json = customer.getAttributesJson();
        if (json == null || json.isBlank()) {
            customer.setAttributesJson("{\"tag\":\"" + tag + "\"}");
        } else if (!json.contains(tag)) {
            customer.setAttributesJson(json.replace("}", ",\"tag\":\"" + tag + "\"}"));
        }
        customers.save(customer);
    }

    private Campaign require(UUID id) {
        return campaigns.findByIdAndTenantIdAndDeletedFalse(id, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("Campaign not found"));
    }

    private void history(UUID tenantId, Message msg, String oldStatus, String newStatus, String wamid) {
        MessageStatusHistory h = new MessageStatusHistory();
        h.setTenantId(tenantId);
        h.setMessageId(msg.getId());
        h.setOldStatus(oldStatus);
        h.setNewStatus(newStatus);
        h.setStatusTimestamp(Instant.now());
        h.setMetaMessageId(wamid);
        statusHistory.save(h);
    }

    private void audit(UUID tenantId, String type, UUID ref, String desc) {
        // Timeline-style audit for campaign entity uses customer-less outbox + optional primary customer skipped
        outbox(tenantId, "Campaign", ref, type, "{\"desc\":\"" + desc.replace("\"", "'") + "\"}");
    }

    private void outbox(UUID tenantId, String aggregateType, UUID aggregateId, String eventType, String payload) {
        OutboxEvent e = new OutboxEvent();
        e.setTenantId(tenantId);
        e.setAggregateType(aggregateType);
        e.setAggregateId(aggregateId);
        e.setEventType(eventType);
        e.setPayload(payload);
        e.setStatus("CREATED");
        outbox.save(e);
    }

    private String normalizePhone(String mobile) {
        String d = mobile == null ? "" : mobile.replaceAll("\\D", "");
        if (d.length() == 10) d = "91" + d;
        return d;
    }

    @SuppressWarnings("unchecked")
    private String extractId(Map<String, Object> meta) {
        Object messagesObj = meta.get("messages");
        if (messagesObj instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Map<?, ?> m) {
            return String.valueOf(m.get("id"));
        }
        return "wamid.fallback." + UUID.randomUUID();
    }
}
