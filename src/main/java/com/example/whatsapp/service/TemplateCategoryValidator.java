package com.example.whatsapp.service;

import com.example.whatsapp.domain.TemplateCategory;
import com.example.whatsapp.exception.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Application-side category guidance only. Meta remains the final classifier.
 */
@Component
public class TemplateCategoryValidator {

    private static final List<String> PROMO_TOKENS = List.of(
            "off", "discount", "sale", "offer", "buy", "shop now", "promo", "coupon",
            "limited time", "limited offer", "buy now", "welcome100");

    private static final Pattern PRICE_AND_CTA = Pattern.compile(
            "(?i)(₹|rs\\.?|inr).{0,40}(buy|shop|order now|check details|grab)");

    public List<String> validate(TemplateCategory category, String body) {
        List<String> issues = new ArrayList<>();
        if (category == null) {
            issues.add("Category is required (MARKETING, UTILITY, or AUTHENTICATION).");
            return issues;
        }
        if (!StringUtils.hasText(body)) {
            issues.add("Template body is required.");
            return issues;
        }
        if (category == TemplateCategory.UTILITY && looksPromotional(body)) {
            issues.add("Utility templates must be transactional/non-promotional and related to a customer action. "
                    + "Promotional wording belongs in MARKETING. Meta remains the final classifier.");
        }
        if (category == TemplateCategory.MARKETING && !looksPromotional(body) && looksTransactionalOnly(body)) {
            issues.add("This copy looks transactional. Consider UTILITY if it is about an existing order, "
                    + "payment, delivery, or appointment. Meta remains the final classifier.");
        }
        return issues;
    }

    public void rejectUtilityIfPromotional(TemplateCategory category, String body) {
        if (category == TemplateCategory.UTILITY && looksPromotional(body)) {
            throw new BusinessException(
                    "Cannot save as UTILITY: body contains promotional intent. "
                            + "Use MARKETING for product promotion, pricing with purchase CTA, discounts, or offers. "
                            + "Meta remains the final classifier.",
                    HttpStatus.BAD_REQUEST);
        }
    }

    public boolean looksPromotional(String body) {
        if (!StringUtils.hasText(body)) {
            return false;
        }
        String lower = body.toLowerCase(Locale.ROOT);
        for (String token : PROMO_TOKENS) {
            if (lower.contains(token)) {
                return true;
            }
        }
        return PRICE_AND_CTA.matcher(body).find();
    }

    public Map<String, String> categoryGuidance(TemplateCategory category) {
        if (category == TemplateCategory.UTILITY) {
            return Map.of(
                    "category", "UTILITY",
                    "warning", "Meta may review and reclassify templates based on message content.",
                    "guidance", "Utility templates must be transactional/non-promotional and related to a customer action.");
        }
        if (category == TemplateCategory.AUTHENTICATION) {
            return Map.of(
                    "category", "AUTHENTICATION",
                    "warning", "Meta may review and reclassify templates based on message content.",
                    "guidance", "Authentication templates are for one-time passwords and verification codes only.");
        }
        return Map.of(
                "category", "MARKETING",
                "warning", "Meta may review and reclassify templates based on message content.",
                "guidance", "Marketing templates are intended for promotions, product discovery, offers and re-engagement.");
    }

    private boolean looksTransactionalOnly(String body) {
        String lower = body.toLowerCase(Locale.ROOT);
        return lower.contains("order") || lower.contains("payment") || lower.contains("appointment")
                || lower.contains("shipped") || lower.contains("delivery");
    }
}
