package com.whatsflow.crm.repository;

import com.whatsflow.crm.domain.Conversion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConversionRepository extends JpaRepository<Conversion, UUID> {
    Optional<Conversion> findByIdAndTenantIdAndDeletedFalse(UUID id, UUID tenantId);
    List<Conversion> findByTenantIdAndCampaignIdAndDeletedFalse(UUID tenantId, UUID campaignId);
    List<Conversion> findByTenantIdAndCustomerIdAndDeletedFalse(UUID tenantId, UUID customerId);
}
