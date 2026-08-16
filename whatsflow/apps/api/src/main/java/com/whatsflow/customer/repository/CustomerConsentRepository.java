package com.whatsflow.customer.repository;

import com.whatsflow.customer.domain.CustomerConsent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CustomerConsentRepository extends JpaRepository<CustomerConsent, UUID> {
    Optional<CustomerConsent> findByIdAndTenantIdAndDeletedFalse(UUID id, UUID tenantId);
    List<CustomerConsent> findByTenantIdAndCustomerIdAndDeletedFalse(UUID tenantId, UUID customerId);
    Optional<CustomerConsent> findByTenantIdAndCustomerIdAndChannelAndDeletedFalse(
            UUID tenantId, UUID customerId, String channel);
}
