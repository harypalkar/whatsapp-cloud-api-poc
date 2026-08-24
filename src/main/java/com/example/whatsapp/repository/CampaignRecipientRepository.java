package com.example.whatsapp.repository;

import com.example.whatsapp.entity.CampaignRecipient;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CampaignRecipientRepository extends JpaRepository<CampaignRecipient, Long> {

    List<CampaignRecipient> findByCampaignId(Long campaignId);

    Optional<CampaignRecipient> findByWamid(String wamid);

    long countByCampaignIdAndStatus(Long campaignId, String status);
}
