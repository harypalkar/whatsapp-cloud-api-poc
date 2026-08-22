package com.whatsflow.customer.repository;

import com.whatsflow.customer.domain.CustomerMarketingEligibilityHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CustomerMarketingEligibilityHistoryRepository
        extends JpaRepository<CustomerMarketingEligibilityHistory, UUID> {

    List<CustomerMarketingEligibilityHistory> findByTenantIdAndCustomerIdAndDeletedFalseOrderByCreatedDateDesc(
            UUID tenantId, UUID customerId);

    long countByTenantIdAndCustomerIdAndProviderErrorCodeAndDeletedFalse(
            UUID tenantId, UUID customerId, String providerErrorCode);
}
