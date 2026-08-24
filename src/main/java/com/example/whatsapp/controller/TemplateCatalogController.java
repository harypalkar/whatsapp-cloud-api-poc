package com.example.whatsapp.controller;

import com.example.whatsapp.domain.TemplateCategory;
import com.example.whatsapp.dto.TemplateUpsertRequest;
import com.example.whatsapp.entity.WhatsAppTemplate;
import com.example.whatsapp.service.TemplateCatalogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/templates")
@RequiredArgsConstructor
@Tag(name = "Templates", description = "Local template catalog. Meta remains the final classifier.")
public class TemplateCatalogController {

    private final TemplateCatalogService templateCatalogService;

    @GetMapping
    public ResponseEntity<List<WhatsAppTemplate>> list() {
        return ResponseEntity.ok(templateCatalogService.list());
    }

    @PostMapping
    public ResponseEntity<WhatsAppTemplate> create(@Valid @RequestBody TemplateUpsertRequest request) {
        return ResponseEntity.ok(templateCatalogService.create(request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<WhatsAppTemplate> update(
            @PathVariable Long id, @Valid @RequestBody TemplateUpsertRequest request) {
        return ResponseEntity.ok(templateCatalogService.update(id, request));
    }

    @PostMapping("/{id}/validate")
    @Operation(summary = "Application-side category validation. Meta remains the final classifier.")
    public ResponseEntity<Map<String, Object>> validate(@PathVariable Long id) {
        return ResponseEntity.ok(templateCatalogService.validate(id));
    }

    @PostMapping("/validate")
    public ResponseEntity<Map<String, Object>> validateBody(
            @RequestParam TemplateCategory category, @RequestBody String body) {
        return ResponseEntity.ok(templateCatalogService.validateBody(category, body));
    }

    @PostMapping("/sync-meta")
    @Operation(summary = "Store Meta's returned template status/category. Meta remains the final classifier.")
    public ResponseEntity<Map<String, Object>> syncMeta() {
        return ResponseEntity.ok(templateCatalogService.syncFromMeta());
    }
}
