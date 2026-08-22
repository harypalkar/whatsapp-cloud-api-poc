package com.whatsflow.message.repository;


import com.whatsflow.message.domain.Message;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface MessageRepository extends JpaRepository<Message, UUID> {
    Page<Message> findByTenantIdAndConversationIdAndDeletedFalseOrderByCreatedDateAsc(UUID tenantId, UUID conversationId, Pageable pageable);
    Page<Message> findByTenantIdAndConversationIdAndDeletedFalseOrderByCreatedDateDesc(UUID tenantId, UUID conversationId, Pageable pageable);
    Page<Message> findByTenantIdAndCustomerIdAndDirectionAndDeletedFalseOrderByCreatedDateDesc(
            UUID tenantId, UUID customerId, String direction, Pageable pageable);
    Optional<Message> findByWaMessageId(String waMessageId);
    Optional<Message> findFirstByTenantIdAndConversationIdAndDeletedFalseOrderByCreatedDateDesc(
            UUID tenantId, UUID conversationId);
}
