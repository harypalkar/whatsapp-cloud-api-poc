package com.whatsflow.common.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {
    List<OutboxEvent> findByTenantIdAndEventTypeAndDeletedFalse(UUID tenantId, String eventType);
    long countByTenantIdAndAggregateIdAndEventTypeAndDeletedFalse(UUID tenantId, UUID aggregateId, String eventType);
}
