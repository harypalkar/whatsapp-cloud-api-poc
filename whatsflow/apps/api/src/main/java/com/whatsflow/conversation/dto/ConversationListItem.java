package com.whatsflow.conversation.dto;

import java.time.Instant;
import java.util.UUID;

public record ConversationListItem(
        UUID id,
        UUID customerId,
        String customerName,
        String customerMobile,
        String lastMessagePreview,
        Instant lastMessageAt,
        Instant lastCustomerMessageAt,
        int unreadCount,
        String status,
        Instant createdDate,
        Instant modifiedDate,
        boolean demoContact
) {}
