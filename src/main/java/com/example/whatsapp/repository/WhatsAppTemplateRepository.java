package com.example.whatsapp.repository;

import com.example.whatsapp.domain.TemplateCategory;
import com.example.whatsapp.entity.WhatsAppTemplate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface WhatsAppTemplateRepository extends JpaRepository<WhatsAppTemplate, Long> {

    List<WhatsAppTemplate> findByCompanyId(Long companyId);

    Optional<WhatsAppTemplate> findByCompanyIdAndId(Long companyId, Long id);

    Optional<WhatsAppTemplate> findByCompanyIdAndNameIgnoreCase(Long companyId, String name);

    List<WhatsAppTemplate> findByCompanyIdAndCategory(Long companyId, TemplateCategory category);
}
