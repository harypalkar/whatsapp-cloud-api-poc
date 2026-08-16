package com.whatsflow.campaign.service;

import com.whatsflow.campaign.domain.Campaign;
import com.whatsflow.campaign.domain.CampaignRecipient;
import com.whatsflow.campaign.repository.CampaignRecipientRepository;
import com.whatsflow.campaign.repository.CampaignRepository;
import com.whatsflow.crm.domain.Conversion;
import com.whatsflow.crm.domain.Lead;
import com.whatsflow.crm.repository.ConversionRepository;
import com.whatsflow.crm.repository.LeadRepository;
import com.whatsflow.crm.service.CustomerTimelineService;
import com.whatsflow.exception.NotFoundException;
import com.whatsflow.tenant.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Service
public class CampaignConversionService {
    private final ConversionRepository conversions;
    private final LeadRepository leads;
    private final CampaignRepository campaigns;
    private final CampaignRecipientRepository recipients;
    private final CustomerTimelineService timeline;
    private final CampaignEventService events;
    private final CampaignAnalyticsService analytics;

    public CampaignConversionService(ConversionRepository conversions, LeadRepository leads,
                                     CampaignRepository campaigns, CampaignRecipientRepository recipients,
                                     CustomerTimelineService timeline, CampaignEventService events,
                                     CampaignAnalyticsService analytics) {
        this.conversions = conversions;
        this.leads = leads;
        this.campaigns = campaigns;
        this.recipients = recipients;
        this.timeline = timeline;
        this.events = events;
        this.analytics = analytics;
    }

    @Transactional
    public Conversion convert(UUID leadId, BigDecimal amountInr) {
        UUID tenantId = TenantContext.requireTenantId();
        Lead lead = leads.findById(leadId).orElseThrow(() -> new NotFoundException("Lead not found"));
        if (!tenantId.equals(lead.getTenantId())) {
            throw new NotFoundException("Lead not found");
        }
        lead.setStatus("WON");
        lead.setActualValue(amountInr);
        lead.setConvertedAt(Instant.now());
        lead.setScore(Math.max(lead.getScore(), 95));
        leads.save(lead);

        Conversion conv = new Conversion();
        conv.setTenantId(tenantId);
        conv.setLeadId(leadId);
        conv.setCustomerId(lead.getCustomerId());
        conv.setCampaignId(lead.getCampaignId());
        conv.setAmount(amountInr == null ? BigDecimal.ZERO : amountInr);
        conv.setCurrency("INR");
        conv.setSource("CAMPAIGN");
        conv.setConvertedAt(Instant.now());

        recipients.findFirstByTenantIdAndCustomerIdAndDeletedFalseOrderByCreatedDateDesc(tenantId, lead.getCustomerId())
                .ifPresent(r -> {
                    conv.setCampaignRecipientId(r.getId());
                    if (conv.getCampaignId() == null) conv.setCampaignId(r.getCampaignId());
                    r.setStatus("CONVERTED");
                    r.setConversionId(null); // set after save
                    recipients.save(r);
                });

        conversions.save(conv);

        if (conv.getCampaignRecipientId() != null) {
            CampaignRecipient r = recipients.findById(conv.getCampaignRecipientId()).orElse(null);
            if (r != null) {
                r.setConversionId(conv.getId());
                recipients.save(r);
            }
        }

        if (conv.getCampaignId() != null) {
            Campaign c = campaigns.findByIdAndTenantIdAndDeletedFalse(conv.getCampaignId(), tenantId).orElse(null);
            if (c != null) {
                c.setConversionCount(c.getConversionCount() + 1);
                c.setRevenue((c.getRevenue() == null ? BigDecimal.ZERO : c.getRevenue()).add(conv.getAmount()));
                campaigns.save(c);
                events.record(tenantId, conv.getCampaignId(), conv.getCampaignRecipientId(),
                        "CONVERSION_CREATED", "{\"amount\":" + conv.getAmount() + "}");
                analytics.recomputeAndPersist(conv.getCampaignId());
            }
        }

        timeline.record(tenantId, lead.getCustomerId(), "CONVERSION", conv.getId(),
                "Converted revenue " + conv.getAmount());
        return conv;
    }
}
