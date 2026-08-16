package com.whatsflow.whatsapp.api;

import com.whatsflow.common.api.ApiResponse;
import com.whatsflow.demo.service.DemoCatalogService;
import com.whatsflow.whatsapp.service.WhatsAppBusinessProfileService;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/v1/whatsapp")
@Tag(name = "WhatsApp")
public class WhatsAppAccountController {

    private final DemoCatalogService catalog;
    private final WhatsAppBusinessProfileService profile;

    public WhatsAppAccountController(DemoCatalogService catalog, WhatsAppBusinessProfileService profile) {
        this.catalog = catalog;
        this.profile = profile;
    }

    @GetMapping("/account")
    public ApiResponse<Object> account() {
        Object wa = catalog.fullCatalog().get("whatsapp");
        return ApiResponse.ok(wa instanceof Map ? wa : Map.of());
    }

    @GetMapping("/profile")
    public ApiResponse<Map<String, Object>> profile() {
        return ApiResponse.ok(profile.senderProfileCard());
    }

    @PostMapping("/profile/sync")
    public ApiResponse<Map<String, Object>> syncProfile() {
        return ApiResponse.ok(profile.syncFromMeta(), "WhatsApp business profile synced from Meta");
    }

    @PostMapping("/profile/update")
    public ApiResponse<Map<String, Object>> updateProfile(@RequestBody(required = false) Map<String, String> body) {
        return ApiResponse.ok(profile.updateOnMeta(body), "WhatsApp business profile updated on Meta");
    }
}
