package com.example.whatsapp.service;

import com.example.whatsapp.domain.CampaignStatus;
import com.example.whatsapp.domain.SendSkipReason;
import com.example.whatsapp.domain.TemplateStatus;
import com.example.whatsapp.dto.CampaignCreateRequest;
import com.example.whatsapp.dto.CategorySendRequest;
import com.example.whatsapp.dto.SendResult;
import com.example.whatsapp.entity.Campaign;
import com.example.whatsapp.entity.CampaignRecipient;
import com.example.whatsapp.entity.Customer;
import com.example.whatsapp.entity.WhatsAppTemplate;
import com.example.whatsapp.exception.BusinessException;
import com.example.whatsapp.exception.ResourceNotFoundException;
import com.example.whatsapp.repository.CampaignRecipientRepository;
import com.example.whatsapp.repository.CampaignRepository;
import com.example.whatsapp.repository.CustomerRepository;
import com.example.whatsapp.repository.WhatsAppTemplateRepository;
import com.example.whatsapp.tenant.Tenants;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class CampaignSendService {

    private final CampaignRepository campaignRepository;
    private final CampaignRecipientRepository recipientRepository;
    private final CustomerRepository customerRepository;
    private final WhatsAppTemplateRepository templateRepository;
    private final MarketingSendPolicyService policyService;
    private final CompliantTemplateSendService sendService;
    private final CustomerCrmService customerCrmService;

    public List<Campaign> list() {
        return campaignRepository.findByCompanyIdOrderByCreatedAtDesc(Tenants.currentCompanyId());
    }

    public Campaign get(Long id) {
        return campaignRepository.findByCompanyIdAndId(Tenants.currentCompanyId(), id)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign not found: " + id));
    }

    @Transactional
    public Campaign create(CampaignCreateRequest request) {
        Long companyId = Tenants.currentCompanyId();
        WhatsAppTemplate template = requireTemplate(companyId, request.getTemplateName());
        Campaign campaign = campaignRepository.save(Campaign.builder()
                .companyId(companyId)
                .name(request.getName())
                .promoCode(request.getPromoCode())
                .status(CampaignStatus.DRAFT)
                .templateId(template.getId())
                .templateName(template.getName())
                .category(template.getCategory())
                .language(StringUtils.hasText(request.getLanguage()) ? request.getLanguage() : template.getLanguage())
                .body(template.getBody())
                .build());
        for (Customer customer : resolveAudience(companyId, request)) {
            recipientRepository.save(CampaignRecipient.builder()
                    .companyId(companyId)
                    .campaignId(campaign.getId())
                    .customerId(customer.getId())
                    .mobile(customer.getMobile())
                    .status("PENDING")
                    .retryable(false)
                    .build());
        }
        return campaign;
    }

    @Transactional
    public Map<String, Object> importExcelAndSend(MultipartFile file, String templateName, String campaignName, boolean sendNow) {
        if (!StringUtils.hasText(templateName)) {
            throw new BusinessException("Select an approved template to send to the Excel list.", HttpStatus.BAD_REQUEST);
        }
        var imported = customerCrmService.importCustomerList(file);
        if (imported.getCustomers().isEmpty()) {
            throw new BusinessException("No valid WhatsApp numbers found in the Excel file.", HttpStatus.BAD_REQUEST);
        }
        CampaignCreateRequest request = new CampaignCreateRequest();
        request.setName(StringUtils.hasText(campaignName) ? campaignName : "Excel list " + LocalDateTime.now());
        request.setTemplateName(templateName.trim());
        request.setCustomerIds(imported.getCustomerIds());
        Campaign campaign = create(request);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("imported", imported.getCustomers().size());
        out.put("created", imported.getCreated());
        out.put("updated", imported.getUpdated());
        out.put("skippedRows", imported.getSkipped());
        out.put("customerIds", imported.getCustomerIds());
        out.put("campaignId", campaign.getId());
        out.put("campaignName", campaign.getName());
        out.put("templateName", campaign.getTemplateName());
        out.put("preview", preview(campaign.getId()));
        if (sendNow) {
            out.put("send", send(campaign.getId()));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> preview(Long id) {
        Campaign campaign = get(id);
        WhatsAppTemplate template = requireTemplate(campaign.getCompanyId(), campaign.getTemplateName());
        List<CampaignRecipient> recipients = recipientRepository.findByCampaignId(id);
        int eligible = 0;
        int optedOut = 0;
        int blocked = 0;
        int waiting = 0;
        for (CampaignRecipient recipient : recipients) {
            Customer customer = customerRepository.findById(recipient.getCustomerId()).orElse(null);
            var skip = policyService.evaluate(customer, template, campaign.getCategory());
            if (skip.isEmpty()) {
                eligible++;
            } else if (skip.get() == SendSkipReason.SKIPPED_OPTED_OUT || skip.get() == SendSkipReason.SKIPPED_NOT_OPTED_IN) {
                optedOut++;
            } else if (skip.get() == SendSkipReason.SKIPPED_TEMPORARILY_BLOCKED) {
                blocked++;
            } else {
                waiting++;
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("campaignName", campaign.getName());
        out.put("template", campaign.getTemplateName());
        out.put("category", campaign.getCategory());
        out.put("status", campaign.getStatus());
        out.put("approved", template.getStatus() == TemplateStatus.APPROVED);
        out.put("recipientCount", recipients.size());
        out.put("eligible", eligible);
        out.put("optedOut", optedOut);
        out.put("temporarilyBlocked", blocked);
        out.put("otherSkipped", waiting);
        out.put("canSend", template.getStatus() == TemplateStatus.APPROVED && eligible > 0);
        out.put("note", "Approved templates can be sent without the customer saying Hi first. Meta remains the delivery authority.");
        return out;
    }

    @Transactional
    public Map<String, Object> send(Long id) {
        Campaign campaign = get(id);
        WhatsAppTemplate template = requireTemplate(campaign.getCompanyId(), campaign.getTemplateName());
        if (template.getStatus() != TemplateStatus.APPROVED) {
            throw new BusinessException("Cannot send: selected template is not APPROVED.", HttpStatus.BAD_REQUEST);
        }
        campaign.setStatus(CampaignStatus.SENDING);
        campaignRepository.save(campaign);

        List<SendResult> results = new ArrayList<>();
        int sent = 0;
        int skipped = 0;
        int failed = 0;
        for (CampaignRecipient recipient : recipientRepository.findByCampaignId(id)) {
            Customer customer = customerRepository.findById(recipient.getCustomerId()).orElse(null);
            CategorySendRequest req = new CategorySendRequest();
            req.setMobile(recipient.getMobile());
            req.setCustomerId(recipient.getCustomerId());
            req.setCustomerName(customer != null ? customer.getName() : null);
            req.setTemplateName(template.getName());
            req.setLanguage(campaign.getLanguage());
            req.setCampaignId(campaign.getId());
            if (customer != null && StringUtils.hasText(customer.getName())) {
                req.setBodyParameters(List.of(customer.getName()));
            }
            SendResult result = sendService.send(req, campaign.getCategory());
            results.add(result);
            recipient.setUpdatedAt(LocalDateTime.now());
            recipient.setWamid(result.getWamid());
            recipient.setErrorCode(result.getMetaErrorCode());
            recipient.setErrorMessage(result.getMetaErrorMessage() != null ? result.getMetaErrorMessage() : result.getSkipReason());
            recipient.setRetryable(false);
            if ("SENT".equals(result.getStatus())) {
                recipient.setStatus("SENT");
                sent++;
            } else if (result.getSkipReason() != null) {
                recipient.setStatus("SKIPPED");
                recipient.setSkipReason(result.getSkipReason());
                skipped++;
            } else {
                recipient.setStatus("FAILED");
                failed++;
            }
            recipientRepository.save(recipient);
        }
        campaign.setStatus(CampaignStatus.SENT);
        campaignRepository.save(campaign);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("campaignId", campaign.getId());
        out.put("sent", sent);
        out.put("skipped", skipped);
        out.put("failed", failed);
        out.put("results", results);
        return out;
    }

    @Transactional
    public Campaign cancel(Long id) {
        Campaign campaign = get(id);
        if (campaign.getStatus() == CampaignStatus.SENT || campaign.getStatus() == CampaignStatus.SENDING) {
            throw new BusinessException("Cannot cancel a campaign that already started sending.", HttpStatus.BAD_REQUEST);
        }
        campaign.setStatus(CampaignStatus.CANCELLED);
        return campaignRepository.save(campaign);
    }

    public Map<String, Object> analytics(Long id) {
        get(id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sent", recipientRepository.countByCampaignIdAndStatus(id, "SENT"));
        out.put("skipped", recipientRepository.countByCampaignIdAndStatus(id, "SKIPPED"));
        out.put("failed", recipientRepository.countByCampaignIdAndStatus(id, "FAILED"));
        out.put("pending", recipientRepository.countByCampaignIdAndStatus(id, "PENDING"));
        return out;
    }

    private WhatsAppTemplate requireTemplate(Long companyId, String name) {
        return templateRepository.findByCompanyIdAndNameIgnoreCase(companyId, name)
                .or(() -> templateRepository.findByCompanyIdAndNameIgnoreCase(1L, name))
                .orElseThrow(() -> new ResourceNotFoundException("Template not found: " + name));
    }

    private List<Customer> resolveAudience(Long companyId, CampaignCreateRequest request) {
        Set<Long> ids = new LinkedHashSet<>();
        if (request.getCustomerIds() != null) {
            ids.addAll(request.getCustomerIds());
        }
        List<Customer> customers = new ArrayList<>();
        if (ids.isEmpty() && (request.getMobiles() == null || request.getMobiles().isEmpty())) {
            customers.addAll(customerRepository.findByCompanyId(companyId));
            return customers;
        }
        for (Long id : ids) {
            customerRepository.findByCompanyIdAndId(companyId, id).ifPresent(customers::add);
        }
        if (request.getMobiles() != null) {
            for (String mobile : request.getMobiles()) {
                customerRepository.findByCompanyIdAndMobile(companyId, CustomerCrmService.normalizeMobile(mobile))
                        .ifPresent(customers::add);
            }
        }
        return customers;
    }
}
