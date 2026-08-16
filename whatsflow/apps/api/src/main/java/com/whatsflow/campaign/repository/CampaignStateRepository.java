package com.whatsflow.campaign.repository;

import com.whatsflow.campaign.domain.CampaignState;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignStateRepository extends JpaRepository<CampaignState, UUID> {
    List<CampaignState> findByTenantIdAndCampaignIdAndDeletedFalse(UUID tenantId, UUID campaignId);

    List<CampaignState> findByTenantIdAndCampaignIdAndStateAndDeletedFalse(UUID tenantId, UUID campaignId, String state);

    List<CampaignState> findByTenantIdAndStateAndDeletedFalse(UUID tenantId, String state);

    List<CampaignState> findTop50ByStateAndDeletedFalseOrderByLastActivityAtAsc(String state);

    Optional<CampaignState> findFirstByTenantIdAndCustomerIdAndStateInAndDeletedFalseOrderByLastActivityAtDesc(
            UUID tenantId, UUID customerId, List<String> states);

    Optional<CampaignState> findByIdAndTenantIdAndDeletedFalse(UUID id, UUID tenantId);

    long countByTenantIdAndCampaignIdAndInterestIgnoreCaseAndDeletedFalse(UUID tenantId, UUID campaignId, String interest);
}
