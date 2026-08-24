package com.example.whatsapp.service;

import com.example.whatsapp.domain.MarketingEligibility;
import com.example.whatsapp.domain.SendSkipReason;
import com.example.whatsapp.domain.TemplateCategory;
import com.example.whatsapp.domain.TemplateStatus;
import com.example.whatsapp.dto.CategorySendRequest;
import com.example.whatsapp.dto.SendResult;
import com.example.whatsapp.dto.SendTemplateRequest;
import com.example.whatsapp.dto.WhatsAppTemplateRequest;
import com.example.whatsapp.entity.Customer;
import com.example.whatsapp.entity.MessageEvent;
import com.example.whatsapp.entity.WhatsAppTemplate;
import com.example.whatsapp.exception.WhatsAppApiException;
import com.example.whatsapp.repository.CustomerRepository;
import com.example.whatsapp.repository.MessageEventRepository;
import com.example.whatsapp.repository.WhatsAppTemplateRepository;
import com.example.whatsapp.tenant.Tenants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Business-initiated approved templates do not require the customer to send Hi first.
 * Marketing still requires opt-in and eligibility. Meta remains the delivery authority.
 */
@Service
@RequiredArgsConstructor
public class CompliantTemplateSendService {

    private final WhatsAppService whatsAppService;
    private final WhatsAppCredentialResolver credentialResolver;
    private final CustomerRepository customerRepository;
    private final WhatsAppTemplateRepository templateRepository;
    private final MarketingSendPolicyService policyService;
    private final MarketingEligibilityService eligibilityService;
    private final MetaDeliveryExceptionHandler metaErrors;
    private final MessageEventRepository messageEventRepository;

    @Transactional
    public SendResult sendPromo(SendTemplateRequest request) {
        var creds = credentialResolver.resolve();
        CategorySendRequest mapped = new CategorySendRequest();
        mapped.setMobile(request.getMobile());
        mapped.setCustomerName(request.getCustomerName());
        mapped.setTemplateName(creds.getTemplateName());
        mapped.setLanguage(creds.getTemplateLanguage());
        if (StringUtils.hasText(request.getCustomerName()) || StringUtils.hasText(request.getPromoCode())) {
            mapped.setBodyParameters(List.of(
                    StringUtils.hasText(request.getCustomerName()) ? request.getCustomerName() : "Customer",
                    StringUtils.hasText(request.getPromoCode()) ? request.getPromoCode() : "WELCOME100"));
        }
        return send(mapped, TemplateCategory.MARKETING);
    }

    @Transactional
    public SendResult send(CategorySendRequest request, TemplateCategory expectedCategory) {
        Long companyId = Tenants.currentCompanyId();
        String mobile = normalizeMobile(request.getMobile());
        Customer customer = resolveCustomer(companyId, request, mobile);
        WhatsAppTemplate template = resolveTemplate(companyId, request.getTemplateName(), expectedCategory);

        Optional<SendSkipReason> skip = policyService.evaluate(customer, template, expectedCategory);
        if (skip.isPresent()) {
            SendResult result = skipped(customer, mobile, request.getCampaignId(), template, skip.get());
            recordEvent(companyId, customer, request.getCampaignId(), template, result);
            return result;
        }

        try {
            Map<String, Object> meta = sendTemplateWithTransientRetry(WhatsAppTemplateRequest.builder()
                    .mobile(mobile)
                    .templateName(template.getName())
                    .languageCode(StringUtils.hasText(request.getLanguage()) ? request.getLanguage() : template.getLanguage())
                    .bodyParameters(request.getBodyParameters())
                    .build());
            String wamid = extractWamid(meta);
            eligibilityService.onMarketingAccepted(customer);
            SendResult result = SendResult.builder()
                    .customerId(customer.getId())
                    .mobile(mobile)
                    .campaignId(request.getCampaignId())
                    .templateName(template.getName())
                    .category(template.getCategory())
                    .status("SENT")
                    .wamid(wamid)
                    .retryable(false)
                    .customerEligibility(customer.getMarketingEligibility())
                    .build();
            recordEvent(companyId, customer, request.getCampaignId(), template, result);
            return result;
        } catch (WhatsAppApiException ex) {
            if (metaErrors.is131049(ex.getMetaErrorCode())) {
                metaErrors.applyFailedDelivery(customer, ex.getMetaErrorCode(), ex.getMessage());
                customerRepository.save(customer);
            }
            SendResult result = SendResult.builder()
                    .customerId(customer.getId())
                    .mobile(mobile)
                    .campaignId(request.getCampaignId())
                    .templateName(template.getName())
                    .category(template.getCategory())
                    .status("FAILED")
                    .metaErrorCode(ex.getMetaErrorCode())
                    .metaErrorMessage(ex.getMessage())
                    .retryable(false)
                    .customerEligibility(customer.getMarketingEligibility())
                    .build();
            recordEvent(companyId, customer, request.getCampaignId(), template, result);
            return result;
        }
    }

    private SendResult skipped(
            Customer customer,
            String mobile,
            Long campaignId,
            WhatsAppTemplate template,
            SendSkipReason reason) {
        return SendResult.builder()
                .customerId(customer != null ? customer.getId() : null)
                .mobile(mobile)
                .campaignId(campaignId)
                .templateName(template != null ? template.getName() : null)
                .category(template != null ? template.getCategory() : null)
                .status(reason.name())
                .retryable(false)
                .skipReason(reason.name())
                .customerEligibility(customer != null ? customer.getMarketingEligibility() : null)
                .build();
    }

    private Customer resolveCustomer(Long companyId, CategorySendRequest request, String mobile) {
        if (request.getCustomerId() != null) {
            return customerRepository.findByCompanyIdAndId(companyId, request.getCustomerId()).orElse(null);
        }
        return customerRepository.findByCompanyIdAndMobile(companyId, mobile)
                .or(() -> customerRepository.findByMobile(mobile))
                .orElseGet(() -> customerRepository.save(Customer.builder()
                        .companyId(companyId)
                        .mobile(mobile)
                        .name(StringUtils.hasText(request.getCustomerName()) ? request.getCustomerName() : mobile)
                        .optedIn(true)
                        .marketingOptIn(true)
                        .marketingOptInSource("direct-send")
                        .marketingEligibility(MarketingEligibility.WAITING_FOR_ENGAGEMENT)
                        .build()));
    }

    private WhatsAppTemplate resolveTemplate(Long companyId, String name, TemplateCategory fallback) {
        return templateRepository.findByCompanyIdAndNameIgnoreCase(companyId, name)
                .or(() -> templateRepository.findByCompanyIdAndNameIgnoreCase(1L, name))
                .orElseGet(() -> WhatsAppTemplate.builder()
                        .companyId(companyId)
                        .name(name)
                        .language("en")
                        .category(fallback != null ? fallback : TemplateCategory.MARKETING)
                        .status(TemplateStatus.APPROVED)
                        .build());
    }

    private void recordEvent(
            Long companyId,
            Customer customer,
            Long campaignId,
            WhatsAppTemplate template,
            SendResult result) {
        messageEventRepository.save(MessageEvent.builder()
                .companyId(companyId)
                .customerId(customer != null ? customer.getId() : null)
                .campaignId(campaignId)
                .templateName(template != null ? template.getName() : result.getTemplateName())
                .category(template != null && template.getCategory() != null ? template.getCategory().name() : null)
                .wamid(result.getWamid())
                .status(result.getStatus())
                .errorCode(result.getMetaErrorCode())
                .errorMessage(result.getMetaErrorMessage() != null ? result.getMetaErrorMessage() : result.getSkipReason())
                .build());
    }

    private Map<String, Object> sendTemplateWithTransientRetry(WhatsAppTemplateRequest request) {
        WhatsAppApiException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                return whatsAppService.sendTemplateMessage(request);
            } catch (WhatsAppApiException ex) {
                last = ex;
                if (metaErrors.is131049(ex.getMetaErrorCode()) || metaErrors.isNoRetry(ex.getMetaErrorCode())
                        || !ex.isRetryable() || attempt == 2) {
                    throw ex;
                }
                try {
                    Thread.sleep(250L * (1L << attempt));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw ex;
                }
            }
        }
        throw last;
    }

    @SuppressWarnings("unchecked")
    private String extractWamid(Map<String, Object> body) {
        if (body == null || !(body.get("messages") instanceof List<?> list) || list.isEmpty()) {
            return null;
        }
        if (list.get(0) instanceof Map<?, ?> first) {
            Object id = first.get("id");
            return id != null ? id.toString() : null;
        }
        return null;
    }

    private static String normalizeMobile(String mobile) {
        if (mobile == null) {
            return null;
        }
        String digits = mobile.replaceAll("\\D", "");
        if (digits.length() == 10) {
            return "91" + digits;
        }
        return digits;
    }
}
