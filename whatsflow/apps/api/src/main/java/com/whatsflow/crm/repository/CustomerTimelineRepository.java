package com.whatsflow.crm.repository;

import com.whatsflow.crm.domain.CustomerTimelineEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CustomerTimelineRepository extends JpaRepository<CustomerTimelineEvent, UUID> {
    List<CustomerTimelineEvent> findByTenantIdAndCustomerIdAndDeletedFalseOrderByCreatedDateDesc(
            UUID tenantId, UUID customerId);
}
