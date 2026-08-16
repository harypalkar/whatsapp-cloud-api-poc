package com.whatsflow.whatsapp.test;

import jakarta.validation.constraints.NotBlank;

public record WhatsAppTestTextRequest(
        @NotBlank String toMobile,
        @NotBlank String body
) {}
