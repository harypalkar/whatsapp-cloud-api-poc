package com.whatsflow.whatsapp.test;

import com.whatsflow.common.api.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Thin WhatsApp test APIs for Relayvo feature validation.
 * Separate from the standalone WhatsApp Cloud API POC application.
 */
@RestController
@RequestMapping("/v1/whatsapp/test")
@Tag(name = "WhatsApp Test (Relayvo)")
public class WhatsAppTestController {
    private final WhatsAppTestService service;

    public WhatsAppTestController(WhatsAppTestService service) {
        this.service = service;
    }

    @GetMapping("/status")
    @Operation(summary = "WhatsApp test module status (no secrets)")
    public ApiResponse<Map<String, Object>> status() {
        return ApiResponse.ok(service.status());
    }

    @PostMapping("/send-template")
    @Operation(summary = "Send a WhatsApp template via Relayvo provider (mock or meta)")
    public ApiResponse<Map<String, Object>> sendTemplate(@Valid @RequestBody WhatsAppTestTemplateRequest req) {
        return ApiResponse.ok(service.sendTemplate(req), "Template send accepted");
    }

    @PostMapping("/send-text")
    @Operation(summary = "Send a WhatsApp text message (24h session rules still apply on Meta)")
    public ApiResponse<Map<String, Object>> sendText(@Valid @RequestBody WhatsAppTestTextRequest req) {
        return ApiResponse.ok(service.sendText(req), "Text send accepted");
    }
}
