package com.whatsflow.customer.domain;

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
@Table(name = "customer_segment_rules")
public class CustomerSegmentRule extends TenantEntity {

    @Column(name = "segment_id", nullable = false)
    private UUID segmentId;

    @Column(name = "field_name", nullable = false, length = 128)
    private String fieldName;

    @Column(nullable = false, length = 32)
    private String operator;

    @Column(name = "value_text", length = 500)
    private String valueText;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder = 0;
}
