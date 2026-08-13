package com.whatsflow.message.domain;

import com.whatsflow.common.domain.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "message_status_history")
public class MessageStatusHistory extends TenantEntity {

    @Column(name = "message_id", nullable = false)
    private UUID messageId;

    @Column(name = "old_status", length = 32)
    private String oldStatus;

    @Column(name = "new_status", nullable = false, length = 32)
    private String newStatus;

    @Column(name = "status_timestamp")
    private Instant statusTimestamp;

    @Column(name = "meta_message_id", length = 128)
    private String metaMessageId;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "error_message", length = 500)
    private String errorMessage;
}
