package com.example.whatsapp.controller;

import com.example.whatsapp.dto.CampaignCreateRequest;
import com.example.whatsapp.entity.Campaign;
import com.example.whatsapp.service.CampaignSendService;
import com.example.whatsapp.service.PlatformAnalyticsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/campaigns")
@RequiredArgsConstructor
@Tag(name = "Campaigns", description = "Direct approved-template campaigns. No customer Hi required.")
public class CampaignSendController {

    private final CampaignSendService campaignSendService;
    private final PlatformAnalyticsService analyticsService;

    @GetMapping
    public ResponseEntity<List<Campaign>> list() {
        return ResponseEntity.ok(campaignSendService.list());
    }

    @PostMapping
    public ResponseEntity<Campaign> create(@Valid @RequestBody CampaignCreateRequest request) {
        return ResponseEntity.ok(campaignSendService.create(request));
    }

    @PostMapping(value = "/from-excel", consumes = "multipart/form-data")
    @Operation(summary = "Add Excel numbers to the portal and send the selected template to that list")
    public ResponseEntity<Map<String, Object>> fromExcel(
            @RequestParam("file") MultipartFile file,
            @RequestParam("templateName") String templateName,
            @RequestParam(value = "campaignName", required = false) String campaignName,
            @RequestParam(value = "sendNow", defaultValue = "true") boolean sendNow) {
        return ResponseEntity.ok(campaignSendService.importExcelAndSend(file, templateName, campaignName, sendNow));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Campaign> get(@PathVariable Long id) {
        return ResponseEntity.ok(campaignSendService.get(id));
    }

    @PostMapping("/{id}/preview")
    @Operation(summary = "Preview eligible vs opted-out vs 131049-blocked recipients")
    public ResponseEntity<Map<String, Object>> preview(@PathVariable Long id) {
        return ResponseEntity.ok(campaignSendService.preview(id));
    }

    @PostMapping("/{id}/send")
    @Operation(summary = "Send approved template directly. Does not require the customer to message first.")
    public ResponseEntity<Map<String, Object>> send(@PathVariable Long id) {
        return ResponseEntity.ok(campaignSendService.send(id));
    }

    @GetMapping("/{id}/analytics")
    public ResponseEntity<Map<String, Object>> analytics(@PathVariable Long id) {
        return ResponseEntity.ok(analyticsService.campaign(id));
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<Campaign> cancel(@PathVariable Long id) {
        return ResponseEntity.ok(campaignSendService.cancel(id));
    }
}
