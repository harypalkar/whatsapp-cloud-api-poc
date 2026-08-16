package com.whatsflow.customer.repository;

import com.whatsflow.customer.domain.CustomerSegment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CustomerSegmentRepository extends JpaRepository<CustomerSegment, UUID> {
    Optional<CustomerSegment> findByIdAndTenantIdAndDeletedFalse(UUID id, UUID tenantId);
    List<CustomerSegment> findByTenantIdAndDeletedFalse(UUID tenantId);
    List<CustomerSegment> findByTenantIdAndStatusAndDeletedFalse(UUID tenantId, String status);
}
