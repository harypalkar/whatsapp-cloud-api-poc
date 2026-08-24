package com.example.whatsapp.repository;

import com.example.whatsapp.entity.Campaign;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CampaignRepository extends JpaRepository<Campaign, Long> {

    List<Campaign> findByCompanyIdOrderByCreatedAtDesc(Long companyId);

    Optional<Campaign> findByCompanyIdAndId(Long companyId, Long id);

    long countByCompanyId(Long companyId);
}
