package com.whatsflow.crm.domain;

import com.whatsflow.common.domain.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "customer_timeline_events")
public class CustomerTimelineEvent extends TenantEntity {

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(name = "event_reference_id")
    private UUID eventReferenceId;

    @Column(name = "event_description", nullable = false, length = 500)
    private String eventDescription;

    @Column(name = "metadata_json", columnDefinition = "TEXT")
    private String metadataJson;
}
