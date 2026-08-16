package com.whatsflow.whatsapp.test;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

/**
 * Thin WhatsApp test payload for Relayvo — does not depend on the POC app.
 */
public record WhatsAppTestTemplateRequest(
        @NotBlank String toMobile,
        @NotBlank String templateName,
        String language,
        List<String> bodyParams
) {}
