package com.whatsflow.webhook.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.whatsflow.campaign.repository.CampaignRecipientRepository;
import com.whatsflow.campaign.service.CampaignFlowEngine;
import com.whatsflow.config.WhatsAppProperties;
import com.whatsflow.conversation.domain.Conversation;
import com.whatsflow.conversation.repository.ConversationRepository;
import com.whatsflow.crm.domain.FollowUpTask;
import com.whatsflow.crm.domain.Lead;
import com.whatsflow.crm.repository.FollowUpTaskRepository;
import com.whatsflow.crm.repository.LeadRepository;
import com.whatsflow.crm.service.CustomerTimelineService;
import com.whatsflow.customer.domain.Customer;
import com.whatsflow.customer.repository.CustomerRepository;
import com.whatsflow.demo.config.DemoProperties;
import com.whatsflow.identity.repository.UserAccountRepository;
import com.whatsflow.message.domain.Message;
import com.whatsflow.message.domain.MessageStatusHistory;
import com.whatsflow.message.repository.MessageRepository;
import com.whatsflow.message.repository.MessageStatusHistoryRepository;
import com.whatsflow.webhook.domain.WebhookEvent;
import com.whatsflow.webhook.repository.WebhookEventRepository;
import com.whatsflow.whatsapp.domain.WhatsAppAccount;
import com.whatsflow.whatsapp.repository.WhatsAppAccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class WebhookService {
    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

    private final WhatsAppProperties props;
    private final DemoProperties demo;
    private final WebhookEventRepository events;
    private final MessageRepository messages;
    private final MessageStatusHistoryRepository statusHistory;
    private final CustomerRepository customers;
    private final ConversationRepository conversations;
    private final CampaignRecipientRepository recipients;
    private final LeadRepository leads;
    private final FollowUpTaskRepository tasks;
    private final CustomerTimelineService timeline;
    private final WhatsAppAccountRepository accounts;
    private final UserAccountRepository users;
    private final CampaignFlowEngine flowEngine;
    private final ObjectMapper mapper;

    public WebhookService(WhatsAppProperties props, DemoProperties demo, WebhookEventRepository events,
                          MessageRepository messages, MessageStatusHistoryRepository statusHistory,
                          CustomerRepository customers, ConversationRepository conversations,
                          CampaignRecipientRepository recipients, LeadRepository leads,
                          FollowUpTaskRepository tasks, CustomerTimelineService timeline,
                          WhatsAppAccountRepository accounts, UserAccountRepository users,
                          CampaignFlowEngine flowEngine,
                          ObjectMapper mapper) {
        this.props = props;
        this.demo = demo;
        this.events = events;
        this.messages = messages;
        this.statusHistory = statusHistory;
        this.customers = customers;
        this.conversations = conversations;
        this.recipients = recipients;
        this.leads = leads;
        this.tasks = tasks;
        this.timeline = timeline;
        this.accounts = accounts;
        this.users = users;
        this.flowEngine = flowEngine;
        this.mapper = mapper;
    }

    public boolean verify(String mode, String token, String challenge) {
        return "subscribe".equals(mode) && props.getVerifyToken().equals(token) && challenge != null;
    }

    @Transactional
    public void handle(String rawBody) {
        WebhookEvent event = new WebhookEvent();
        event.setPayloadJson(rawBody);
        event.setEventType("whatsapp");
        event.setProcessStatus("RECEIVED");
        events.save(event);
        try {
            JsonNode root = mapper.readTree(rawBody);
            JsonNode value = root.path("entry").path(0).path("changes").path(0).path("value");
            String phoneNumberId = value.path("metadata").path("phone_number_id").asText(null);
            UUID tenantId = resolveTenant(phoneNumberId);

            JsonNode statuses = value.path("statuses");
            if (statuses.isArray()) {
                for (JsonNode st : statuses) {
                    processStatus(tenantId, st);
                }
            }

            JsonNode inboundMessages = value.path("messages");
            if (inboundMessages.isArray()) {
                for (JsonNode m : inboundMessages) {
                    processInbound(tenantId, m);
                }
            }

            event.setTenantId(tenantId);
            event.setProcessStatus("PROCESSED");
        } catch (Exception ex) {
            log.warn("Webhook process error: {}", ex.getMessage());
            event.setProcessStatus("FAILED");
        }
        events.save(event);
    }

    /** Demo/mock helper — simulate customer reply without Meta. */
    @Transactional
    public void simulateInboundReply(UUID tenantId, String mobile, String text) {
        String rawDigits = mobile.replaceAll("\\D", "");
        final String digits = rawDigits.length() == 10 ? "91" + rawDigits : rawDigits;
        customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, digits)
                .or(() -> customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, "+" + digits))
                .orElseThrow(() -> new IllegalArgumentException("Customer not found: " + mobile));
        com.fasterxml.jackson.databind.node.ObjectNode fake = mapper.createObjectNode();
        fake.put("from", digits);
        fake.put("id", "wamid.sim." + System.currentTimeMillis());
        fake.put("type", "text");
        fake.set("text", mapper.createObjectNode().put("body", text));
        processInbound(tenantId, fake);
    }

    private UUID resolveTenant(String phoneNumberId) {
        if (phoneNumberId != null) {
            Optional<WhatsAppAccount> acc = accounts.findByPhoneNumberIdAndDeletedFalse(phoneNumberId);
            if (acc.isPresent()) {
                return acc.get().getTenantId();
            }
        }
        return users.findByEmailIgnoreCaseAndDeletedFalse(demo.getEmail())
                .map(u -> u.getTenantId())
                .orElse(null);
    }

    private void processStatus(UUID tenantId, JsonNode st) {
        String id = st.path("id").asText(null);
        String status = st.path("status").asText(null);
        if (id == null || status == null) return;
        String normalized = status.toUpperCase(Locale.ROOT);
        messages.findByWaMessageId(id).ifPresent(m -> {
            if (tenantId != null && m.getTenantId() != null && !m.getTenantId().equals(tenantId)) {
                return;
            }
            String old = m.getDeliveryStatus();
            if (normalized.equalsIgnoreCase(old)) {
                return;
            }
            m.setDeliveryStatus(normalized);
            Instant now = Instant.now();
            if ("DELIVERED".equals(normalized)) m.setDeliveredAt(now);
            if ("READ".equals(normalized)) m.setReadAt(now);
            if ("FAILED".equals(normalized)) {
                m.setFailedAt(now);
                if (st.has("errors")) {
                    String err = st.get("errors").toString();
                    m.setMetaErrorsJson(err.length() > 4000 ? err.substring(0, 4000) : err);
                }
            }
            messages.save(m);

            MessageStatusHistory h = new MessageStatusHistory();
            h.setTenantId(m.getTenantId());
            h.setMessageId(m.getId());
            h.setOldStatus(old);
            h.setNewStatus(normalized);
            h.setStatusTimestamp(now);
            h.setMetaMessageId(id);
            statusHistory.save(h);

            recipients.findByTenantIdAndWaMessageIdAndDeletedFalse(m.getTenantId(), id).ifPresent(r -> {
                r.setStatus(normalized);
                recipients.save(r);
            });

            if (m.getCustomerId() != null) {
                timeline.record(m.getTenantId(), m.getCustomerId(), "MESSAGE_" + normalized, m.getId(),
                        "Message " + normalized + " (webhook)");
            }
        });
    }

    private void processInbound(UUID tenantId, JsonNode m) {
        if (tenantId == null) {
            log.warn("Inbound webhook skipped — tenant not resolved");
            return;
        }
        String from = m.path("from").asText(null);
        String wamid = m.path("id").asText(null);
        String type = m.path("type").asText("text");
        String body = extractBody(m, type);
        if (from == null || body == null) return;

        if (wamid != null && messages.findByWaMessageId(wamid).isPresent()) {
            return; // idempotent
        }

        String mobile = from.startsWith("+") ? from : "+" + from;
        Customer customer = customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, mobile)
                .or(() -> customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, from))
                .orElseGet(() -> {
                    Customer c = new Customer();
                    c.setTenantId(tenantId);
                    c.setMobileE164(mobile);
                    c.setName("WhatsApp " + from.substring(Math.max(0, from.length() - 4)));
                    c.setOptedIn(true);
                    c.setAttributesJson("{\"source\":\"webhook\",\"tag\":\"INBOUND\"}");
                    return customers.save(c);
                });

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
        inbound.setType(type);
        inbound.setBody(body);
        inbound.setWaMessageId(wamid);
        inbound.setDeliveryStatus("RECEIVED");
        messages.save(inbound);

        conv.setLastMessagePreview(body.length() > 200 ? body.substring(0, 200) : body);
        Instant now = Instant.now();
        conv.setLastCustomerMessageAt(now);
        conv.setWindowExpiresAt(now.plus(24, ChronoUnit.HOURS));
        conv.setUnreadCount(conv.getUnreadCount() + 1);
        conv.setStatus("OPEN");
        conversations.save(conv);

        timeline.record(tenantId, customer.getId(), "CUSTOMER_REPLIED", inbound.getId(),
                "Customer replied: " + body);

        recipients.findFirstByTenantIdAndCustomerIdAndDeletedFalseOrderByCreatedDateDesc(tenantId, customer.getId())
                .ifPresent(r -> {
                    r.setReplyReceived(true);
                    r.setRepliedAt(Instant.now());
                    recipients.save(r);
                    inbound.setCampaignId(r.getCampaignId());
                    messages.save(inbound);
                });

        // Interactive campaign flow takes priority over keyword promo automation
        boolean flowHandled = flowEngine.handleInboundReply(tenantId, customer, body, wamid, inbound.getId());
        if (flowHandled) {
            return;
        }

        String normalized = body.toLowerCase(Locale.ROOT).trim();
        if (normalized.contains("interested")
                || normalized.equals("yes")
                || normalized.startsWith("yes ")
                || normalized.equals("y")
                || normalized.contains("i am interested")) {
            applyInterestedAutomation(tenantId, customer, conv);
        }
    }

    private void applyInterestedAutomation(UUID tenantId, Customer customer, Conversation conv) {
        Lead lead = leads.findByTenantIdAndCustomerIdAndDeletedFalse(tenantId, customer.getId())
                .orElseGet(() -> {
                    Lead l = new Lead();
                    l.setTenantId(tenantId);
                    l.setCustomerId(customer.getId());
                    l.setSource("WHATSAPP_PROMO");
                    return l;
                });
        lead.setConversationId(conv.getId());
        lead.setStatus("INTERESTED");
        lead.setScore(85);
        users.findByEmailIgnoreCaseAndDeletedFalse(demo.getEmail()).ifPresent(u -> {
            lead.setAssignedAgentId(u.getId());
            conv.setAssignedUserId(u.getId());
            conversations.save(conv);
        });
        leads.save(lead);

        customer.setAttributesJson(mergeTag(customer.getAttributesJson(), "HOT_LEAD"));
        customers.save(customer);

        FollowUpTask task = new FollowUpTask();
        task.setTenantId(tenantId);
        task.setCustomerId(customer.getId());
        task.setConversationId(conv.getId());
        task.setLeadId(lead.getId());
        task.setAssignedAgentId(lead.getAssignedAgentId());
        task.setTitle("Follow up on promo interest");
        task.setDescription("Customer replied Interested to " + demo.getPromoCode());
        task.setDueDate(Instant.now().plusSeconds(3600));
        task.setStatus("PENDING");
        tasks.save(task);

        timeline.record(tenantId, customer.getId(), "LEAD_STATUS_CHANGED", lead.getId(),
                "Lead INTERESTED · score 85 · HOT_LEAD · agent assigned");
        timeline.record(tenantId, customer.getId(), "FOLLOW_UP_CREATED", task.getId(),
                "Follow-up task created");
    }

    private String mergeTag(String json, String tag) {
        if (json == null || json.isBlank()) {
            return "{\"tag\":\"" + tag + "\"}";
        }
        if (json.contains(tag)) return json;
        return json.replace("}", ",\"tag\":\"" + tag + "\"}");
    }

    private String extractBody(JsonNode m, String type) {
        return switch (type == null ? "text" : type) {
            case "text" -> m.path("text").path("body").asText(null);
            case "button" -> m.path("button").path("text").asText(m.path("button").path("payload").asText(null));
            case "interactive" -> {
                JsonNode button = m.path("interactive").path("button_reply");
                if (!button.isMissingNode()) yield button.path("title").asText(null);
                JsonNode list = m.path("interactive").path("list_reply");
                if (!list.isMissingNode()) yield list.path("title").asText(null);
                yield null;
            }
            default -> "[" + type + "]";
        };
    }
}
