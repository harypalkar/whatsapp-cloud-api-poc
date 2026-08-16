package com.whatsflow.customer.repository;

import com.whatsflow.customer.domain.CustomerSegmentRule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CustomerSegmentRuleRepository extends JpaRepository<CustomerSegmentRule, UUID> {
    Optional<CustomerSegmentRule> findByIdAndTenantIdAndDeletedFalse(UUID id, UUID tenantId);
    List<CustomerSegmentRule> findByTenantIdAndSegmentIdAndDeletedFalseOrderBySortOrderAsc(
            UUID tenantId, UUID segmentId);
}
