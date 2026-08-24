package com.example.whatsapp.controller;

import com.example.whatsapp.config.WhatsAppProperties;
import com.example.whatsapp.service.WhatsAppCredentialResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/settings")
@RequiredArgsConstructor
@Tag(name = "Settings", description = "Non-secret tenant/display configuration. Meta owns the WhatsApp display name.")
public class SettingsController {

    private final WhatsAppProperties properties;
    private final WhatsAppCredentialResolver credentialResolver;

    @GetMapping
    @Operation(summary = "Show configured phone number ID and requested display name. Meta is authoritative.")
    public ResponseEntity<Map<String, Object>> current() {
        var creds = credentialResolver.resolve();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("companyId", creds.getCompanyId());
        out.put("phoneNumberId", creds.getPhoneNumberId());
        out.put("displayPhoneNumber", creds.getDisplayPhoneNumber());
        out.put("displayName", properties.getDisplayName());
        out.put("apiVersion", creds.getApiVersion());
        out.put("tokenConfigured", creds.getAccessToken() != null && !creds.getAccessToken().isBlank());
        out.put("displayNameNote",
                "WhatsApp sender display name is controlled by Meta WhatsApp Business Manager. "
                        + "This app never sends a display-name field on the Graph payload.");
        return ResponseEntity.ok(out);
    }
}
