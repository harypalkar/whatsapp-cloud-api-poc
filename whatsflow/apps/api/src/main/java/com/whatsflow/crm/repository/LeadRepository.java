package com.whatsflow.crm.repository;

import com.whatsflow.crm.domain.Lead;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LeadRepository extends JpaRepository<Lead, UUID> {
    Optional<Lead> findByTenantIdAndCustomerIdAndDeletedFalse(UUID tenantId, UUID customerId);
    List<Lead> findByTenantIdAndDeletedFalseOrderByModifiedDateDesc(UUID tenantId);
}
