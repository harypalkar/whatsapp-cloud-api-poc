package com.whatsflow.campaign.repository;

import com.whatsflow.campaign.domain.CampaignState;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignStateRepository extends JpaRepository<CampaignState, UUID> {
    List<CampaignState> findByTenantIdAndCampaignIdAndDeletedFalse(UUID tenantId, UUID campaignId);

    List<CampaignState> findByTenantIdAndCampaignIdAndStateAndDeletedFalse(UUID tenantId, UUID campaignId, String state);

    List<CampaignState> findByTenantIdAndStateAndDeletedFalse(UUID tenantId, String state);

    List<CampaignState> findByTenantIdAndCampaignIdAndCustomerIdAndStateAndDeletedFalse(
            UUID tenantId, UUID campaignId, UUID customerId, String state);

    Optional<CampaignState> findFirstByTenantIdAndCampaignIdAndCustomerIdAndStateInAndDeletedFalse(
            UUID tenantId, UUID campaignId, UUID customerId, Collection<String> states);

    List<CampaignState> findTop50ByStateAndDeletedFalseOrderByLastActivityAtAsc(String state);

    Optional<CampaignState> findFirstByTenantIdAndCustomerIdAndStateInAndDeletedFalseOrderByLastActivityAtDesc(
            UUID tenantId, UUID customerId, List<String> states);

    List<CampaignState> findByTenantIdAndCustomerIdAndStateAndDeletedFalseOrderByLastActivityAtDesc(
            UUID tenantId, UUID customerId, String state);

    Optional<CampaignState> findFirstByTenantIdAndLastProviderMessageIdAndStateAndDeletedFalse(
            UUID tenantId, String lastProviderMessageId, String state);

    List<CampaignState> findTop20ByStateAndLastActivityAtBeforeAndDeletedFalseOrderByLastActivityAtAsc(
            String state, Instant before);

    long countByTenantIdAndCampaignIdAndInterestIgnoreCaseAndDeletedFalse(UUID tenantId, UUID campaignId, String interest);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE CampaignState s
            SET s.state = 'RUNNING', s.lastActivityAt = :now
            WHERE s.id = :id AND s.state = 'QUEUED' AND s.deleted = false
            """)
    int claimQueued(@Param("id") UUID id, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE CampaignState s
            SET s.state = 'RUNNING', s.lastActivityAt = :now
            WHERE s.id = :id AND s.state = 'WAITING_FOR_REPLY' AND s.deleted = false
            """)
    int claimWaitingReply(@Param("id") UUID id, @Param("now") Instant now);
}
