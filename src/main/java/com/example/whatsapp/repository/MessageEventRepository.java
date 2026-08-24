package com.example.whatsapp.repository;

import com.example.whatsapp.entity.MessageEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MessageEventRepository extends JpaRepository<MessageEvent, Long> {

    List<MessageEvent> findByCompanyIdOrderByCreatedAtDesc(Long companyId);

    List<MessageEvent> findByCampaignId(Long campaignId);

    long countByCompanyIdAndStatus(Long companyId, String status);

    long countByCompanyIdAndErrorCode(Long companyId, String errorCode);

    long countByCampaignIdAndStatus(Long campaignId, String status);

    long countByCampaignIdAndErrorCode(Long campaignId, String errorCode);
}
