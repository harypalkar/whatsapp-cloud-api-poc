package com.whatsflow.conversation.repository;


import com.whatsflow.conversation.domain.Conversation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface ConversationRepository extends JpaRepository<Conversation, UUID> {
    @org.springframework.data.jpa.repository.Query("""
            SELECT c FROM Conversation c
            WHERE c.tenantId = :tenantId AND c.deleted = false
            ORDER BY COALESCE(c.lastMessageAt, c.lastCustomerMessageAt, c.modifiedDate, c.createdDate) DESC
            """)
    Page<Conversation> findByTenantIdAndDeletedFalseOrderByLastMessageAtDescModifiedDateDesc(
            @org.springframework.data.repository.query.Param("tenantId") UUID tenantId, Pageable pageable);
    Optional<Conversation> findByIdAndTenantIdAndDeletedFalse(UUID id, UUID tenantId);
    Optional<Conversation> findByTenantIdAndCustomerIdAndDeletedFalse(UUID tenantId, UUID customerId);
    long countByTenantIdAndDeletedFalse(UUID tenantId);

    @org.springframework.data.jpa.repository.Query("select coalesce(sum(c.unreadCount),0) from Conversation c where c.tenantId = :tenantId and c.deleted = false")
    long sumUnreadByTenantId(@org.springframework.data.repository.query.Param("tenantId") UUID tenantId);
}
