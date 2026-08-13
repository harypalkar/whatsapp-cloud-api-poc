package com.whatsflow.message.repository;

import com.whatsflow.message.domain.MessageStatusHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface MessageStatusHistoryRepository extends JpaRepository<MessageStatusHistory, UUID> {
    List<MessageStatusHistory> findByTenantIdAndMessageIdAndDeletedFalseOrderByCreatedDateAsc(
            UUID tenantId, UUID messageId);
}
