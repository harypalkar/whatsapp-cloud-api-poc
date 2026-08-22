package com.whatsflow.demo.service;

import com.whatsflow.campaign.domain.Campaign;
import com.whatsflow.campaign.domain.CampaignRecipient;
import com.whatsflow.campaign.domain.PromoCode;
import com.whatsflow.campaign.repository.CampaignRecipientRepository;
import com.whatsflow.campaign.repository.CampaignRepository;
import com.whatsflow.campaign.repository.PromoCodeRepository;
import com.whatsflow.config.WhatsAppProperties;
import com.whatsflow.conversation.domain.Conversation;
import com.whatsflow.conversation.repository.ConversationRepository;
import com.whatsflow.crm.service.CustomerTimelineService;
import com.whatsflow.campaign.service.CampaignFlowEngine;
import com.whatsflow.customer.domain.Customer;
import com.whatsflow.customer.domain.MarketingEligibility;
import com.whatsflow.customer.repository.CustomerRepository;
import com.whatsflow.customer.service.MarketingEligibilityService;
import com.whatsflow.demo.config.DemoProperties;
import com.whatsflow.exception.BusinessException;
import com.whatsflow.exception.ErrorCode;
import com.whatsflow.message.domain.Message;
import com.whatsflow.message.domain.MessageStatusHistory;
import com.whatsflow.message.repository.MessageRepository;
import com.whatsflow.message.repository.MessageStatusHistoryRepository;
import com.whatsflow.tenant.TenantContext;
import com.whatsflow.whatsapp.service.WhatsAppSendReadinessService;
import com.whatsflow.whatsapp.spi.WhatsAppProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class DemoPromoService {

    private final DemoProperties demo;
    private final WhatsAppProperties whatsApp;
    private final WhatsAppProvider provider;
    private final CustomerRepository customers;
    private final CampaignRepository campaigns;
    private final CampaignRecipientRepository recipients;
    private final PromoCodeRepository promoCodes;
    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final MessageStatusHistoryRepository statusHistory;
    private final CustomerTimelineService timeline;
    private final WhatsAppSendReadinessService sendReadiness;
    private final MarketingEligibilityService eligibility;
    private final CampaignFlowEngine flowEngine;

    public DemoPromoService(DemoProperties demo, WhatsAppProperties whatsApp, WhatsAppProvider provider,
                            CustomerRepository customers, CampaignRepository campaigns,
                            CampaignRecipientRepository recipients, PromoCodeRepository promoCodes,
                            ConversationRepository conversations, MessageRepository messages,
                            MessageStatusHistoryRepository statusHistory, CustomerTimelineService timeline,
                            WhatsAppSendReadinessService sendReadiness,
                            MarketingEligibilityService eligibility, CampaignFlowEngine flowEngine) {
        this.demo = demo;
        this.whatsApp = whatsApp;
        this.provider = provider;
        this.customers = customers;
        this.campaigns = campaigns;
        this.recipients = recipients;
        this.promoCodes = promoCodes;
        this.conversations = conversations;
        this.messages = messages;
        this.statusHistory = statusHistory;
        this.timeline = timeline;
        this.sendReadiness = sendReadiness;
        this.eligibility = eligibility;
        this.flowEngine = flowEngine;
    }

    @Transactional
    public Map<String, Object> sendCampaignToMobile(String mobileOverride, String fallbackName, boolean confirmReal) {
        sendReadiness.assertCanDeliverToPhone(confirmReal);
        UUID tenantId = TenantContext.requireTenantId();
        String mobile = normalize(mobileOverride);
        Customer customer = customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, mobile)
                .or(() -> customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, "+" + mobile))
                .orElseGet(() -> createCustomer(tenantId, mobile, fallbackName));
        if (StringUtils.hasText(fallbackName) && !StringUtils.hasText(customer.getName())) {
            customer.setName(fallbackName);
            customers.save(customer);
        }
        eligibility.check(customer.getId());
        customer = customers.findById(customer.getId()).orElseThrow();
        Map<String, Object> decision = eligibility.evaluate(customer);
        if (MarketingEligibility.ACTION_SKIP.equals(decision.get("action"))) {
            Map<String, Object> skipped = new LinkedHashMap<>(decision);
            skipped.put("status", "SKIPPED");
            skipped.put("senderDisplay", "Altitude Labs");
            skipped.put("receiver", customer.getMobileE164());
            skipped.put("customerId", customer.getId());
            skipped.put("hint", "Relayvo skipped this send — " + Objects.toString(decision.get("skipReason"), "not eligible")
                    + ". Meta remains the final delivery authority.");
            return skipped;
        }
        Campaign campaign = campaigns.findByTenantIdAndDeletedFalse(tenantId,
                        org.springframework.data.domain.PageRequest.of(0, 50))
                .getContent().stream()
                .filter(c -> demo.getCampaignName().equalsIgnoreCase(c.getName())
                        || "Altitude Higher Level".equalsIgnoreCase(c.getName())
                        || demo.getPromoCode().equalsIgnoreCase(c.getPromoCode()))
                .findFirst()
                .orElseGet(() -> createCampaign(tenantId));
        Map<String, Object> started = flowEngine.start(
                campaign.getId(),
                List.of(customer.getId()),
                "demo-send-" + customer.getId() + "-" + Instant.now().toEpochMilli(),
                true,
                true);
        started.put("senderDisplay", "Altitude Labs");
        started.put("receiver", customer.getMobileE164());
        started.put("customerId", customer.getId());
        started.put("target", customer.getName());
        return started;
    }

    @Transactional
    public Map<String, Object> sendPromo(String mobileOverride) {
        return sendPromo(mobileOverride, false);
    }

    @Transactional
    public Map<String, Object> sendPromo(String mobileOverride, boolean confirmReal) {
        sendReadiness.assertCanDeliverToPhone(confirmReal);
        UUID tenantId = TenantContext.requireTenantId();
        String mobile = normalize(mobileOverride != null ? mobileOverride : demo.getPrimaryCustomerPhone());
        String providerMode = whatsApp.getProvider() == null ? "mock" : whatsApp.getProvider();

        Customer customer = customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, mobile)
                .or(() -> customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, "+" + mobile))
                .orElseGet(() -> createCustomer(tenantId, mobile));

        Campaign campaign = campaigns.findByTenantIdAndDeletedFalse(tenantId,
                        org.springframework.data.domain.PageRequest.of(0, 50))
                .getContent().stream()
                .filter(c -> demo.getCampaignName().equalsIgnoreCase(c.getName())
                        || demo.getPromoCode().equalsIgnoreCase(c.getPromoCode()))
                .findFirst()
                .orElseGet(() -> createCampaign(tenantId));

        promoCodes.findByTenantIdAndCodeIgnoreCaseAndDeletedFalse(tenantId, demo.getPromoCode())
                .orElseGet(() -> createPromo(tenantId, campaign.getId()));

        Conversation conv = conversations.findByTenantIdAndCustomerIdAndDeletedFalse(tenantId, customer.getId())
                .orElseGet(() -> {
                    Conversation c = new Conversation();
                    c.setTenantId(tenantId);
                    c.setCustomerId(customer.getId());
                    c.setStatus("OPEN");
                    return conversations.save(c);
                });

        Message msg = new Message();
        msg.setTenantId(tenantId);
        msg.setConversationId(conv.getId());
        msg.setCustomerId(customer.getId());
        msg.setCampaignId(campaign.getId());
        msg.setDirection("OUT");
        msg.setType("template");
        msg.setTemplateName(demo.getTemplateName());
        msg.setBody(demo.getCampaignName() + " / " + demo.getPromoCode());
        msg.setDeliveryStatus("QUEUED");
        messages.save(msg);
        recordStatus(tenantId, msg, null, "QUEUED", null);

        CampaignRecipient recipient = new CampaignRecipient();
        recipient.setTenantId(tenantId);
        recipient.setCampaignId(campaign.getId());
        recipient.setCustomerId(customer.getId());
        recipient.setPhoneNumber(customer.getMobileE164());
        recipient.setMessageId(msg.getId());
        recipient.setStatus("QUEUED");
        recipients.save(recipient);

        timeline.record(tenantId, customer.getId(), "MESSAGE_QUEUED", msg.getId(),
                "Promo queued: " + demo.getPromoCode());

        if ("meta".equalsIgnoreCase(providerMode) && !StringUtils.hasText(whatsApp.getAccessToken())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "WHATSAPP_PROVIDER=meta but WHATSAPP_TOKEN is empty. Configure .env and restart.");
        }

        Map<String, Object> meta = provider.sendTemplate(
                whatsApp.getPhoneNumberId(),
                whatsApp.getAccessToken(),
                stripPlus(customer.getMobileE164()),
                demo.getTemplateName(),
                "en",
                List.of(Objects.toString(customer.getName(), demo.getPrimaryCustomerName()), demo.getPromoCode()));

        String wamid = extractId(meta);
        msg.setWaMessageId(wamid);
        msg.setDeliveryStatus("SENT");
        msg.setSentAt(Instant.now());
        messages.save(msg);
        recordStatus(tenantId, msg, "QUEUED", "SENT", wamid);

        recipient.setWaMessageId(wamid);
        recipient.setStatus("SENT");
        recipients.save(recipient);

        conv.setLastMessagePreview("Promo " + demo.getPromoCode() + " sent");
        conversations.save(conv);

        timeline.record(tenantId, customer.getId(), "MESSAGE_SENT", msg.getId(),
                "Promo SENT via " + providerMode.toUpperCase(Locale.ROOT) + " (await webhook for DELIVERED/READ)");

        campaign.setStatus("RUNNING");
        campaigns.save(campaign);

        Map<String, Object> out = new LinkedHashMap<>();
        boolean realMeta = "meta".equalsIgnoreCase(providerMode);
        out.put("status", realMeta ? "SENT" : "MOCK_ONLY");
        out.put("deliveredToPhone", realMeta);
        out.put("mode", providerMode.toUpperCase(Locale.ROOT));
        out.put("simulatedDelivery", !realMeta);
        out.put("company", demo.getCompanyName());
        out.put("campaign", campaign.getName());
        out.put("promoCode", demo.getPromoCode());
        out.put("senderDisplay", "Altitude Labs");
        out.put("senderPhone", "+91 95126 18333");
        out.put("receiver", customer.getMobileE164());
        out.put("customerId", customer.getId());
        out.put("conversationId", conv.getId());
        out.put("messageId", msg.getId());
        out.put("metaMessageId", wamid);
        out.put("hint", realMeta
                ? "Check " + Objects.toString(customer.getName(), "the") + " phone for the Altitude Labs template. DELIVERED/READ updates via Meta webhook."
                : "MOCK mode — nothing sent to the phone. Restart API with WHATSFLOW_WHATSAPP_PROVIDER=meta and tokens, then confirmReal=true.");
        return out;
    }

    private Customer createCustomer(UUID tenantId, String mobile) {
        return createCustomer(tenantId, mobile, demo.getPrimaryCustomerName());
    }

    private Customer createCustomer(UUID tenantId, String mobile, String name) {
        Customer c = new Customer();
        c.setTenantId(tenantId);
        c.setMobileE164(mobile.startsWith("+") ? mobile : "+" + mobile);
        c.setName(StringUtils.hasText(name) ? name : demo.getPrimaryCustomerName());
        c.setEmail(c.getName().toLowerCase(Locale.ROOT) + "@demo.whatsflow.ai");
        c.setOptedIn(true);
        c.setAttributesJson("{\"tag\":\"DEMO\",\"city\":\"Mumbai\",\"state\":\"Maharashtra\",\"group\":\"Primary\"}");
        return customers.save(c);
    }

    private Campaign createCampaign(UUID tenantId) {
        Campaign c = new Campaign();
        c.setTenantId(tenantId);
        c.setName(demo.getCampaignName());
        c.setStatus("DRAFT");
        c.setTemplateName(demo.getTemplateName());
        c.setLanguage("en");
        c.setPromoCode(demo.getPromoCode());
        return campaigns.save(c);
    }

    private PromoCode createPromo(UUID tenantId, UUID campaignId) {
        PromoCode p = new PromoCode();
        p.setTenantId(tenantId);
        p.setCampaignId(campaignId);
        p.setCode(demo.getPromoCode());
        p.setDescription("Altitude Labs welcome discount");
        p.setDiscountType("PERCENT");
        p.setDiscountValue(20.0);
        p.setStatus("ACTIVE");
        return promoCodes.save(p);
    }

    private void recordStatus(UUID tenantId, Message msg, String oldStatus, String newStatus, String wamid) {
        MessageStatusHistory h = new MessageStatusHistory();
        h.setTenantId(tenantId);
        h.setMessageId(msg.getId());
        h.setOldStatus(oldStatus);
        h.setNewStatus(newStatus);
        h.setStatusTimestamp(Instant.now());
        h.setMetaMessageId(wamid);
        statusHistory.save(h);
    }

    private String normalize(String raw) {
        String digits = raw == null ? "" : raw.replaceAll("\\D", "");
        if (digits.length() == 10) {
            digits = "91" + digits;
        }
        return digits;
    }

    private String stripPlus(String mobile) {
        return mobile == null ? "" : mobile.replace("+", "");
    }

    @SuppressWarnings("unchecked")
    private String extractId(Map<String, Object> meta) {
        Object messagesObj = meta.get("messages");
        if (messagesObj instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Map<?, ?> m) {
            return String.valueOf(m.get("id"));
        }
        return null;
    }
}
