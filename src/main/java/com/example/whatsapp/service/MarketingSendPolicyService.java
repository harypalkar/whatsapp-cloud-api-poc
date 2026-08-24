package com.example.whatsapp.service;

import com.example.whatsapp.domain.MarketingEligibility;
import com.example.whatsapp.domain.SendSkipReason;
import com.example.whatsapp.domain.TemplateCategory;
import com.example.whatsapp.domain.TemplateStatus;
import com.example.whatsapp.entity.Customer;
import com.example.whatsapp.entity.WhatsAppTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Optional;
import java.util.regex.Pattern;

@Service
public class MarketingSendPolicyService {

    private static final Pattern DIGITS = Pattern.compile("^[1-9][0-9]{9,14}$");

    public Optional<SendSkipReason> evaluate(
            Customer customer,
            WhatsAppTemplate template,
            TemplateCategory requestedCategory) {
        if (customer == null || !isValidMobile(customer.getMobile())) {
            return Optional.of(SendSkipReason.SKIPPED_INVALID_NUMBER);
        }
        if (template == null || template.getStatus() != TemplateStatus.APPROVED) {
            return Optional.of(SendSkipReason.SKIPPED_TEMPLATE_NOT_APPROVED);
        }

        TemplateCategory category = template.getCategory() != null ? template.getCategory() : requestedCategory;
        if (category != TemplateCategory.MARKETING) {
            return Optional.empty();
        }

        if (Boolean.FALSE.equals(customer.getMarketingOptIn()) || Boolean.FALSE.equals(customer.getOptedIn())
                || customer.getMarketingEligibility() == MarketingEligibility.OPTED_OUT) {
            return Optional.of(SendSkipReason.SKIPPED_OPTED_OUT);
        }
        if (customer.getMarketingEligibility() == MarketingEligibility.TEMPORARILY_BLOCKED) {
            return Optional.of(SendSkipReason.SKIPPED_TEMPORARILY_BLOCKED);
        }
        if (!Boolean.TRUE.equals(customer.getMarketingOptIn())) {
            return Optional.of(SendSkipReason.SKIPPED_NOT_OPTED_IN);
        }
        return Optional.empty();
    }

    public boolean isValidMobile(String mobile) {
        if (!StringUtils.hasText(mobile)) {
            return false;
        }
        return DIGITS.matcher(mobile.replaceAll("\\D", "")).matches();
    }
}
