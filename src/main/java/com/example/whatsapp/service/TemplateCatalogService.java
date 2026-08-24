package com.example.whatsapp.service;

import com.example.whatsapp.domain.TemplateCategory;
import com.example.whatsapp.domain.TemplateStatus;
import com.example.whatsapp.dto.TemplateUpsertRequest;
import com.example.whatsapp.entity.WhatsAppTemplate;
import com.example.whatsapp.exception.ResourceNotFoundException;
import com.example.whatsapp.repository.WhatsAppTemplateRepository;
import com.example.whatsapp.tenant.Tenants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class TemplateCatalogService {

    private final WhatsAppTemplateRepository templateRepository;
    private final TemplateCategoryValidator validator;
    private final WhatsAppMetaAdminService metaAdminService;

    public List<WhatsAppTemplate> list() {
        return templateRepository.findByCompanyId(Tenants.currentCompanyId());
    }

    public WhatsAppTemplate get(Long id) {
        return templateRepository.findByCompanyIdAndId(Tenants.currentCompanyId(), id)
                .orElseThrow(() -> new ResourceNotFoundException("Template not found: " + id));
    }

    @Transactional
    public WhatsAppTemplate create(TemplateUpsertRequest request) {
        validator.rejectUtilityIfPromotional(request.getCategory(), request.getBody());
        WhatsAppTemplate template = apply(WhatsAppTemplate.builder()
                .companyId(Tenants.currentCompanyId())
                .build(), request);
        return templateRepository.save(template);
    }

    @Transactional
    public WhatsAppTemplate update(Long id, TemplateUpsertRequest request) {
        validator.rejectUtilityIfPromotional(request.getCategory(), request.getBody());
        return templateRepository.save(apply(get(id), request));
    }

    public Map<String, Object> validate(Long id) {
        WhatsAppTemplate template = get(id);
        return validateBody(template.getCategory(), template.getBody());
    }

    public Map<String, Object> validateBody(TemplateCategory category, String body) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("category", category);
        out.put("issues", validator.validate(category, body));
        out.put("promotional", validator.looksPromotional(body));
        out.putAll(validator.categoryGuidance(category));
        out.put("metaAuthority", "Meta is the final authority on template classification and delivery.");
        return out;
    }

    @Transactional
    @SuppressWarnings("unchecked")
    public Map<String, Object> syncFromMeta() {
        Long companyId = Tenants.currentCompanyId();
        Map<String, Object> meta = metaAdminService.listMessageTemplates();
        Object data = meta.get("templates");
        int upserted = 0;
        if (data instanceof List<?> list) {
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> row)) {
                    continue;
                }
                String name = String.valueOf(row.get("name"));
                String language = row.get("language") != null ? String.valueOf(row.get("language")) : "en";
                String metaCategory = row.get("category") != null ? String.valueOf(row.get("category")) : null;
                String metaStatus = row.get("status") != null ? String.valueOf(row.get("status")) : null;
                WhatsAppTemplate template = templateRepository.findByCompanyIdAndNameIgnoreCase(companyId, name)
                        .orElseGet(() -> WhatsAppTemplate.builder()
                                .companyId(companyId)
                                .name(name)
                                .language(language)
                                .category(toCategory(metaCategory))
                                .status(TemplateStatus.DRAFT)
                                .body("")
                                .build());
                template.setLanguage(language);
                template.setMetaCategory(metaCategory);
                template.setStatus(toStatus(metaStatus));
                if (template.getCategory() == null) {
                    template.setCategory(toCategory(metaCategory));
                }
                if (row.get("id") != null) {
                    template.setMetaTemplateId(String.valueOf(row.get("id")));
                }
                templateRepository.save(template);
                upserted++;
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("upserted", upserted);
        out.put("metaAuthority", "Stored Meta category/status. Meta remains the final classifier.");
        out.put("templates", list());
        return out;
    }

    private static TemplateCategory toCategory(String raw) {
        if (raw == null) {
            return TemplateCategory.MARKETING;
        }
        try {
            return TemplateCategory.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            return TemplateCategory.MARKETING;
        }
    }

    private static TemplateStatus toStatus(String raw) {
        if (raw == null) {
            return TemplateStatus.PENDING;
        }
        return switch (raw.trim().toUpperCase()) {
            case "APPROVED" -> TemplateStatus.APPROVED;
            case "REJECTED" -> TemplateStatus.REJECTED;
            case "PAUSED", "DISABLED" -> TemplateStatus.PAUSED;
            case "PENDING", "IN_APPEAL" -> TemplateStatus.PENDING;
            default -> TemplateStatus.DRAFT;
        };
    }

    private WhatsAppTemplate apply(WhatsAppTemplate template, TemplateUpsertRequest request) {
        template.setName(request.getName().trim());
        template.setCategory(request.getCategory());
        template.setLanguage(request.getLanguage() != null ? request.getLanguage() : "en");
        template.setStatus(request.getStatus() != null ? request.getStatus() : TemplateStatus.DRAFT);
        template.setMetaTemplateId(request.getMetaTemplateId());
        template.setHeader(request.getHeader());
        template.setBody(request.getBody());
        template.setFooter(request.getFooter());
        template.setVariablesJson(request.getVariablesJson());
        template.setButtonsJson(request.getButtonsJson());
        return template;
    }
}
