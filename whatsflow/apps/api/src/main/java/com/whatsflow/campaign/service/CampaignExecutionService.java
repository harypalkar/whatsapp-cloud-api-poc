package com.whatsflow.campaign.service;

import com.whatsflow.campaign.domain.*;
import com.whatsflow.campaign.dto.CampaignValidationResult;
import com.whatsflow.campaign.repository.*;
import com.whatsflow.config.WhatsAppProperties;
import com.whatsflow.conversation.domain.Conversation;
import com.whatsflow.conversation.repository.ConversationRepository;
import com.whatsflow.customer.domain.Customer;
import com.whatsflow.customer.repository.CustomerRepository;
import com.whatsflow.exception.BusinessException;
import com.whatsflow.exception.ErrorCode;
import com.whatsflow.exception.NotFoundException;
import com.whatsflow.message.domain.Message;
import com.whatsflow.message.repository.MessageRepository;
import com.whatsflow.tenant.TenantContext;
import com.whatsflow.whatsapp.spi.WhatsAppProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.*;

@Service
public class CampaignExecutionService {
    private static final Logger log = LoggerFactory.getLogger(CampaignExecutionService.class);

    private final CampaignRepository campaigns;
    private final CampaignExecutionRepository executions;
    private final CampaignRecipientRepository recipients;
    private final CampaignErrorRepository errors;
    private final CampaignVariantRepository variants;
    private final CustomerRepository customers;
    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final CampaignValidationService validation;
    private final CampaignEventService events;
    private final WhatsAppProvider provider;
    private final WhatsAppProperties whatsApp;

    public CampaignExecutionService(CampaignRepository campaigns, CampaignExecutionRepository executions,
                                    CampaignRecipientRepository recipients, CampaignErrorRepository errors,
                                    CampaignVariantRepository variants, CustomerRepository customers,
                                    ConversationRepository conversations, MessageRepository messages,
                                    CampaignValidationService validation, CampaignEventService events,
                                    WhatsAppProvider provider, WhatsAppProperties whatsApp) {
        this.campaigns = campaigns;
        this.executions = executions;
        this.recipients = recipients;
        this.errors = errors;
        this.variants = variants;
        this.customers = customers;
        this.conversations = conversations;
        this.messages = messages;
        this.validation = validation;
        this.events = events;
        this.provider = provider;
        this.whatsApp = whatsApp;
    }

    @Transactional
    public Map<String, Object> launch(UUID campaignId, List<Customer> audience, String idempotencyKey, boolean abTest) {
        UUID tenantId = TenantContext.requireTenantId();
        Campaign campaign = require(campaignId);

        if (StringUtils.hasText(idempotencyKey)) {
            Optional<CampaignExecution> existing = executions.findByTenantIdAndIdempotencyKeyAndDeletedFalse(tenantId, idempotencyKey);
            if (existing.isPresent()) {
                return Map.of(
                        "status", "IDEMPOTENT_REPLAY",
                        "executionId", existing.get().getId(),
                        "campaignId", campaignId,
                        "message", "Launch already processed");
            }
        }

        if ("CANCELLED".equals(campaign.getStatus())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "Cannot launch cancelled campaign");
        }
        if ("PENDING_APPROVAL".equals(campaign.getStatus())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "Campaign is pending approval");
        }

        List<Customer> eligible = audience.stream()
                .filter(Customer::isOptedIn)
                .filter(c -> !c.isBlacklisted())
                .filter(c -> c.getMobileE164() != null && c.getMobileE164().replaceAll("\\D", "").length() >= 10)
                .toList();

        CampaignValidationResult v = validation.validate(campaignId, audience);
        if (!v.isValid()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, String.join("; ", v.getErrors()));
        }
        validation.persistAudienceSnapshot(campaignId, v, "CRM");

        CampaignExecution exec = new CampaignExecution();
        exec.setTenantId(tenantId);
        exec.setCampaignId(campaignId);
        exec.setExecutionNumber(executions.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, campaignId).size() + 1);
        exec.setStatus("QUEUED");
        exec.setIdempotencyKey(StringUtils.hasText(idempotencyKey) ? idempotencyKey : null);
        exec.setStartedAt(Instant.now());
        exec.setQueuedCount(eligible.size());
        executions.save(exec);

        List<CampaignVariant> ab = abTest ? ensureAbVariants(campaign) : List.of();

        Instant now = Instant.now();
        for (Customer customer : eligible) {
            if (recipients.findByTenantIdAndCampaignIdAndCustomerIdAndDeletedFalse(tenantId, campaignId, customer.getId()).isPresent()) {
                continue; // prevent duplicate send
            }
            CampaignRecipient r = new CampaignRecipient();
            r.setTenantId(tenantId);
            r.setCampaignId(campaignId);
            r.setCustomerId(customer.getId());
            r.setPhoneNumber(customer.getMobileE164());
            r.setExecutionId(exec.getId());
            r.setStatus("QUEUED");
            r.setQueuedAt(now);
            r.setTemplateId(campaign.getTemplateId());
            if (!ab.isEmpty()) {
                CampaignVariant variant = ab.get(Math.floorMod(customer.getId().hashCode(), ab.size()));
                r.setVariantId(variant.getId());
            }
            recipients.save(r);
        }

        campaign.setStatus("RUNNING");
        campaign.setScheduleType(campaign.getScheduleType() == null ? "IMMEDIATE" : campaign.getScheduleType());
        campaign.setTotalAudience(v.getTotalAudience());
        campaign.setEligibleCount(v.getEligibleCount());
        campaigns.save(campaign);

        events.record(tenantId, campaignId, null, "CAMPAIGN_LAUNCHED",
                "{\"executionId\":\"" + exec.getId() + "\",\"queued\":" + eligible.size() + "}");

        return Map.of(
                "status", "QUEUED",
                "campaignId", campaignId,
                "executionId", exec.getId(),
                "queued", eligible.size(),
                "provider", provider.id());
    }

    /** Worker: process a batch of queued recipients for a tenant/execution. */
    @Transactional
    public int processQueuedBatch(UUID tenantId, UUID executionId, int batchSize) {
        CampaignExecution exec = executions.findByIdAndTenantIdAndDeletedFalse(executionId, tenantId)
                .orElse(null);
        if (exec == null) return 0;

        Campaign campaign = campaigns.findById(exec.getCampaignId()).orElse(null);
        if (campaign == null) return 0;
        if ("PAUSED".equals(campaign.getStatus()) || "CANCELLED".equals(campaign.getStatus())) {
            return 0;
        }

        var page = recipients.findByTenantIdAndExecutionIdAndStatusAndDeletedFalse(
                tenantId, executionId, "QUEUED", PageRequest.of(0, batchSize));
        int processed = 0;
        for (CampaignRecipient r : page.getContent()) {
            TenantContext.setTenantId(tenantId);
            try {
                sendOne(campaign, r);
                exec.setSentCount(exec.getSentCount() + 1);
                campaign.setSentCount(campaign.getSentCount() + 1);
                processed++;
            } catch (Exception ex) {
                log.warn("Campaign send failed recipient={}: {}", r.getId(), ex.getMessage());
                r.setStatus("FAILED");
                r.setFailedAt(Instant.now());
                r.setFailureReason(ex.getMessage() != null && ex.getMessage().length() > 480
                        ? ex.getMessage().substring(0, 480) : ex.getMessage());
                recipients.save(r);
                CampaignError err = new CampaignError();
                err.setTenantId(tenantId);
                err.setCampaignId(campaign.getId());
                err.setCampaignRecipientId(r.getId());
                err.setErrorMessage(r.getFailureReason());
                err.setRetryable(true);
                errors.save(err);
                exec.setFailedCount(exec.getFailedCount() + 1);
                campaign.setFailedCount(campaign.getFailedCount() + 1);
                events.record(tenantId, campaign.getId(), r.getId(), "MESSAGE_FAILED", "{}");
            }
        }
        if (page.getTotalElements() <= batchSize && page.getNumberOfElements() < batchSize
                || recipients.countByTenantIdAndCampaignIdAndStatusAndDeletedFalse(tenantId, campaign.getId(), "QUEUED") == 0) {
            exec.setStatus("COMPLETED");
            exec.setCompletedAt(Instant.now());
            if (recipients.countByTenantIdAndCampaignIdAndStatusAndDeletedFalse(tenantId, campaign.getId(), "QUEUED") == 0
                    && !"PAUSED".equals(campaign.getStatus())) {
                campaign.setStatus("COMPLETED");
                events.record(tenantId, campaign.getId(), null, "CAMPAIGN_COMPLETED", "{}");
            }
        } else {
            exec.setStatus("RUNNING");
        }
        executions.save(exec);
        campaigns.save(campaign);
        return processed;
    }

    @Transactional
    public void processAllQueued(int batchSize) {
        List<CampaignExecution> open = executions.findAll().stream()
                .filter(e -> !e.isDeleted())
                .filter(e -> "QUEUED".equals(e.getStatus()) || "RUNNING".equals(e.getStatus()))
                .toList();
        for (CampaignExecution exec : open) {
            try {
                processQueuedBatch(exec.getTenantId(), exec.getId(), batchSize);
            } catch (Exception ex) {
                log.warn("Execution {} batch failed: {}", exec.getId(), ex.getMessage());
            } finally {
                TenantContext.clear();
            }
        }
    }

    private void sendOne(Campaign campaign, CampaignRecipient r) {
        r.setStatus("PROCESSING");
        r.setProcessingAt(Instant.now());
        recipients.save(r);

        Customer customer = customers.findByIdAndTenantIdAndDeletedFalse(r.getCustomerId(), campaign.getTenantId())
                .orElseThrow(() -> new NotFoundException("Customer not found"));

        Conversation conv = conversations.findByTenantIdAndCustomerIdAndDeletedFalse(campaign.getTenantId(), customer.getId())
                .orElseGet(() -> {
                    Conversation x = new Conversation();
                    x.setTenantId(campaign.getTenantId());
                    x.setCustomerId(customer.getId());
                    x.setStatus("OPEN");
                    return conversations.save(x);
                });

        String promo = campaign.getPromoCode();
        String template = campaign.getTemplateName();
        if (r.getVariantId() != null) {
            variants.findById(r.getVariantId()).ifPresent(v -> {
                // variant overrides applied below via locals
            });
        }
        Optional<CampaignVariant> variant = r.getVariantId() == null ? Optional.empty() : variants.findById(r.getVariantId());
        if (variant.isPresent()) {
            if (StringUtils.hasText(variant.get().getPromoCode())) promo = variant.get().getPromoCode();
            if (StringUtils.hasText(variant.get().getTemplateName())) template = variant.get().getTemplateName();
        }

        Message msg = new Message();
        msg.setTenantId(campaign.getTenantId());
        msg.setConversationId(conv.getId());
        msg.setCustomerId(customer.getId());
        msg.setCampaignId(campaign.getId());
        msg.setDirection("OUT");
        msg.setType("template");
        msg.setTemplateName(template);
        msg.setBody(resolvePreview(customer.getName(), promo));
        msg.setDeliveryStatus("QUEUED");
        messages.save(msg);

        String phoneId = StringUtils.hasText(campaign.getSenderPhoneNumberId())
                ? campaign.getSenderPhoneNumberId() : whatsApp.getPhoneNumberId();
        Map<String, Object> meta = provider.sendTemplate(
                phoneId, whatsApp.getAccessToken(),
                normalize(customer.getMobileE164()),
                template,
                campaign.getLanguage() == null ? "en" : campaign.getLanguage(),
                List.of(Objects.toString(customer.getName(), "Customer"), Objects.toString(promo, "PROMO")));
        String wamid = extractId(meta);

        msg.setWaMessageId(wamid);
        msg.setDeliveryStatus("SENT");
        msg.setSentAt(Instant.now());
        messages.save(msg);

        r.setMessageId(msg.getId());
        r.setWaMessageId(wamid);
        r.setStatus("SENT");
        r.setSentAt(Instant.now());
        recipients.save(r);

        conv.setLastMessagePreview("Campaign: " + campaign.getName());
        conversations.save(conv);
        events.record(campaign.getTenantId(), campaign.getId(), r.getId(), "MESSAGE_SENT",
                "{\"waMessageId\":\"" + wamid + "\"}");
    }

    private List<CampaignVariant> ensureAbVariants(Campaign campaign) {
        UUID tenantId = campaign.getTenantId();
        List<CampaignVariant> existing = variants.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, campaign.getId());
        if (!existing.isEmpty()) return existing;
        CampaignVariant a = new CampaignVariant();
        a.setTenantId(tenantId);
        a.setCampaignId(campaign.getId());
        a.setCode("A");
        a.setName("Variant A");
        a.setTemplateName(campaign.getTemplateName());
        a.setPromoCode(campaign.getPromoCode());
        a.setSplitPercent(50);
        CampaignVariant b = new CampaignVariant();
        b.setTenantId(tenantId);
        b.setCampaignId(campaign.getId());
        b.setCode("B");
        b.setName("Variant B");
        b.setTemplateName(campaign.getTemplateName());
        b.setPromoCode(campaign.getPromoCode() == null ? "ALT20" : campaign.getPromoCode() + "_B");
        b.setSplitPercent(50);
        return List.of(variants.save(a), variants.save(b));
    }

    private Campaign require(UUID id) {
        return campaigns.findByIdAndTenantIdAndDeletedFalse(id, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("Campaign not found"));
    }

    private String normalize(String mobile) {
        String d = mobile == null ? "" : mobile.replaceAll("\\D", "");
        if (d.length() == 10) d = "91" + d;
        return d;
    }

    private String resolvePreview(String name, String promo) {
        return "Hello " + Objects.toString(name, "Customer")
                + " — special offer. Promo: " + Objects.toString(promo, "");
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
