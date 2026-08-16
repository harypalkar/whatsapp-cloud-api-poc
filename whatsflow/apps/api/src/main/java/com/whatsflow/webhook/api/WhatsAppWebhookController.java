package com.whatsflow.webhook.api;

import com.whatsflow.webhook.service.WebhookService;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * RELAYVO-compatible webhook path alias for Meta WhatsApp Cloud API.
 * Delegates to the same WebhookService as /v1/webhooks/meta/whatsapp.
 */
@RestController
@RequestMapping("/v1/webhooks/whatsapp")
@Tag(name = "WhatsApp Webhooks")
public class WhatsAppWebhookController {
    private final WebhookService webhookService;

    public WhatsAppWebhookController(WebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @GetMapping
    public ResponseEntity<String> verify(@RequestParam(name = "hub.mode", required = false) String mode,
                                         @RequestParam(name = "hub.verify_token", required = false) String token,
                                         @RequestParam(name = "hub.challenge", required = false) String challenge) {
        if (webhookService.verify(mode, token, challenge)) return ResponseEntity.ok(challenge);
        return ResponseEntity.status(403).body("Forbidden");
    }

    @PostMapping
    public ResponseEntity<String> receive(@RequestBody String body) {
        webhookService.handle(body);
        return ResponseEntity.ok("EVENT_RECEIVED");
    }
}
