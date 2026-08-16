package com.whatsflow.campaign.service;

import com.whatsflow.campaign.domain.Campaign;
import com.whatsflow.campaign.dto.CampaignRequest;
import com.whatsflow.campaign.repository.CampaignRepository;
import com.whatsflow.exception.NotFoundException;
import com.whatsflow.tenant.TenantContext;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Service
public class CampaignService {
    private final CampaignRepository repo;
    private final CampaignEventService events;

    public CampaignService(CampaignRepository repo, CampaignEventService events) {
        this.repo = repo;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public Page<Campaign> list(Pageable pageable) {
        return repo.findByTenantIdAndDeletedFalse(TenantContext.requireTenantId(), pageable);
    }

    @Transactional(readOnly = true)
    public Campaign get(UUID id) {
        return require(id);
    }

    @Transactional
    public Campaign create(CampaignRequest req) {
        Campaign c = new Campaign();
        c.setTenantId(TenantContext.requireTenantId());
        apply(c, req);
        c.setStatus("DRAFT");
        if (c.getCost() == null) c.setCost(BigDecimal.ZERO);
        if (c.getRevenue() == null) c.setRevenue(BigDecimal.ZERO);
        Campaign saved = repo.save(c);
        events.record(saved.getTenantId(), saved.getId(), null, "CAMPAIGN_CREATED", "{}");
        return saved;
    }

    @Transactional
    public Campaign update(UUID id, CampaignRequest req) {
        Campaign c = require(id);
        apply(c, req);
        Campaign saved = repo.save(c);
        events.record(saved.getTenantId(), saved.getId(), null, "CAMPAIGN_UPDATED", "{}");
        return saved;
    }

    @Transactional
    public void softDelete(UUID id) {
        Campaign c = require(id);
        c.setDeleted(true);
        repo.save(c);
        events.record(c.getTenantId(), c.getId(), null, "CAMPAIGN_DELETED", "{}");
    }

    @Transactional
    public Campaign duplicate(UUID id) {
        Campaign src = require(id);
        Campaign c = new Campaign();
        c.setTenantId(src.getTenantId());
        c.setName(src.getName() + " (Copy)");
        c.setDescription(src.getDescription());
        c.setObjective(src.getObjective());
        c.setChannel(src.getChannel());
        c.setSenderPhoneNumberId(src.getSenderPhoneNumberId());
        c.setTemplateId(src.getTemplateId());
        c.setTemplateName(src.getTemplateName());
        c.setLanguage(src.getLanguage());
        c.setPromoCode(src.getPromoCode());
        c.setScheduleType("IMMEDIATE");
        c.setTimezone(src.getTimezone());
        c.setApprovalRequired(src.isApprovalRequired());
        c.setStatus("DRAFT");
        c.setCost(BigDecimal.ZERO);
        c.setRevenue(BigDecimal.ZERO);
        return repo.save(c);
    }

    @Transactional
    public Campaign schedule(UUID id, Instant when) {
        Campaign c = require(id);
        c.setScheduledAt(when);
        c.setScheduleType("SCHEDULED");
        c.setStatus("SCHEDULED");
        Campaign saved = repo.save(c);
        events.record(saved.getTenantId(), saved.getId(), null, "CAMPAIGN_SCHEDULED",
                "{\"scheduledAt\":\"" + when + "\"}");
        return saved;
    }

    @Transactional
    public Campaign transition(UUID id, String status) {
        Campaign c = require(id);
        String event = switch (status) {
            case "PAUSED" -> "CAMPAIGN_PAUSED";
            case "RUNNING" -> "CAMPAIGN_RESUMED";
            case "CANCELLED" -> "CAMPAIGN_CANCELLED";
            default -> "CAMPAIGN_STATUS_" + status;
        };
        c.setStatus(status);
        Campaign saved = repo.save(c);
        events.record(saved.getTenantId(), saved.getId(), null, event, "{}");
        return saved;
    }

    private void apply(Campaign c, CampaignRequest req) {
        c.setName(req.name());
        if (req.description() != null) c.setDescription(req.description());
        if (req.objective() != null) c.setObjective(req.objective());
        if (req.channel() != null) c.setChannel(req.channel());
        if (req.senderPhoneNumberId() != null) c.setSenderPhoneNumberId(req.senderPhoneNumberId());
        if (req.templateId() != null) c.setTemplateId(req.templateId());
        if (req.templateName() != null) c.setTemplateName(req.templateName());
        c.setLanguage(req.language() == null ? "en" : req.language());
        if (req.promoCode() != null) c.setPromoCode(req.promoCode());
        if (req.scheduleType() != null) c.setScheduleType(req.scheduleType());
        if (req.scheduledAt() != null) c.setScheduledAt(req.scheduledAt());
        if (req.timezone() != null) c.setTimezone(req.timezone());
        if (req.recurrenceType() != null) c.setRecurrenceType(req.recurrenceType());
        if (req.recurringCron() != null) c.setRecurringCron(req.recurringCron());
        if (req.startDate() != null) c.setStartDate(req.startDate());
        if (req.endDate() != null) c.setEndDate(req.endDate());
        if (req.budget() != null) c.setBudget(req.budget());
        if (req.trackingParamsJson() != null) c.setTrackingParamsJson(req.trackingParamsJson());
        if (req.approvalRequired() != null) c.setApprovalRequired(req.approvalRequired());
        if (!StringUtils.hasText(c.getTemplateName()) && req.templateName() == null) {
            // keep existing
        }
    }

    private Campaign require(UUID id) {
        return repo.findByIdAndTenantIdAndDeletedFalse(id, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("Campaign not found"));
    }
}
