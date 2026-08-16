package com.whatsflow.campaign.service;

import com.whatsflow.campaign.domain.Campaign;
import com.whatsflow.campaign.domain.CampaignAudience;
import com.whatsflow.campaign.dto.CampaignValidationResult;
import com.whatsflow.campaign.repository.CampaignAudienceRepository;
import com.whatsflow.campaign.repository.CampaignRepository;
import com.whatsflow.customer.domain.Customer;
import com.whatsflow.customer.repository.CustomerRepository;
import com.whatsflow.exception.NotFoundException;
import com.whatsflow.tenant.TenantContext;
import com.whatsflow.whatsapp.repository.WhatsAppAccountRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class CampaignValidationService {
    private final CampaignRepository campaigns;
    private final CustomerRepository customers;
    private final CampaignAudienceRepository audiences;
    private final WhatsAppAccountRepository waAccounts;

    public CampaignValidationService(CampaignRepository campaigns, CustomerRepository customers,
                                     CampaignAudienceRepository audiences,
                                     WhatsAppAccountRepository waAccounts) {
        this.campaigns = campaigns;
        this.customers = customers;
        this.audiences = audiences;
        this.waAccounts = waAccounts;
    }

    @Transactional(readOnly = true)
    public CampaignValidationResult validate(UUID campaignId, List<Customer> audienceOverride) {
        UUID tenantId = TenantContext.requireTenantId();
        CampaignValidationResult result = new CampaignValidationResult();
        Campaign c = campaigns.findByIdAndTenantIdAndDeletedFalse(campaignId, tenantId)
                .orElseThrow(() -> new NotFoundException("Campaign not found"));

        if (!StringUtils.hasText(c.getName())) {
            result.addError("Campaign name is required");
        }
        if (!StringUtils.hasText(c.getTemplateName()) && c.getTemplateId() == null) {
            result.addError("WhatsApp template is required");
        }
        if (c.getTemplateName() != null && c.getTemplateName().contains(" ")) {
            result.addError("Template name must not contain spaces");
        }
        if ("CANCELLED".equals(c.getStatus()) || "COMPLETED".equals(c.getStatus())) {
            result.addError("Campaign status " + c.getStatus() + " cannot be launched");
        }
        if (c.isApprovalRequired() && !"APPROVED".equals(c.getStatus())
                && !"RUNNING".equals(c.getStatus()) && !"SCHEDULED".equals(c.getStatus())) {
            if (!"PENDING_APPROVAL".equals(c.getStatus())) {
                result.addWarning("Campaign requires approval before launch");
            } else {
                result.addError("Campaign is pending approval");
            }
        }
        if (StringUtils.hasText(c.getSenderPhoneNumberId())) {
            boolean senderOk = waAccounts.findAll().stream()
                    .anyMatch(a -> tenantId.equals(a.getTenantId())
                            && c.getSenderPhoneNumberId().equals(a.getPhoneNumberId())
                            && "ACTIVE".equalsIgnoreCase(a.getStatus()));
            if (!senderOk) {
                result.addWarning("Sender phone number not found as ACTIVE WhatsApp account for tenant");
            }
        }
        if ("SCHEDULED".equalsIgnoreCase(c.getScheduleType()) && c.getScheduledAt() == null) {
            result.addError("Scheduled campaigns require scheduledAt");
        }

        List<Customer> audience = audienceOverride != null ? audienceOverride
                : customers.findByTenantIdAndDeletedFalse(tenantId, PageRequest.of(0, 5000)).getContent();

        Set<String> phones = new HashSet<>();
        int invalid = 0, dup = 0, optedOut = 0, blacklisted = 0, eligible = 0, valid = 0;
        for (Customer cust : audience) {
            String phone = normalize(cust.getMobileE164());
            if (phone.length() < 10) {
                invalid++;
                continue;
            }
            if (!phones.add(phone)) {
                dup++;
                continue;
            }
            valid++;
            if (!cust.isOptedIn()) {
                optedOut++;
                continue;
            }
            if (cust.isBlacklisted()) {
                blacklisted++;
                continue;
            }
            eligible++;
        }
        result.setTotalAudience(audience.size());
        result.setValidCount(valid);
        result.setInvalidCount(invalid);
        result.setDuplicateCount(dup);
        result.setOptedOutCount(optedOut);
        result.setBlacklistedCount(blacklisted);
        result.setEligibleCount(eligible);
        if (eligible == 0) {
            result.addError("Campaign contains no eligible customers");
        }
        return result;
    }

    @Transactional
    public CampaignAudience persistAudienceSnapshot(UUID campaignId, CampaignValidationResult v, String sourceType) {
        UUID tenantId = TenantContext.requireTenantId();
        CampaignAudience a = new CampaignAudience();
        a.setTenantId(tenantId);
        a.setCampaignId(campaignId);
        a.setName("Audience " + InstantLabel.now());
        a.setSourceType(sourceType == null ? "CRM" : sourceType);
        a.setTotalCount(v.getTotalAudience());
        a.setValidCount(v.getValidCount());
        a.setInvalidCount(v.getInvalidCount());
        a.setDuplicateCount(v.getDuplicateCount());
        a.setOptedOutCount(v.getOptedOutCount());
        a.setBlacklistedCount(v.getBlacklistedCount());
        a.setEligibleCount(v.getEligibleCount());
        return audiences.save(a);
    }

    private String normalize(String mobile) {
        String d = mobile == null ? "" : mobile.replaceAll("\\D", "");
        if (d.length() == 10) d = "91" + d;
        return d;
    }

    private static final class InstantLabel {
        static String now() { return java.time.Instant.now().toString(); }
    }
}
