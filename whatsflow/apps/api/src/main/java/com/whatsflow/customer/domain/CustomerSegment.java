package com.whatsflow.customer.domain;

import com.whatsflow.common.domain.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(name = "customer_segments")
public class CustomerSegment extends TenantEntity {

    @Column(nullable = false)
    private String name;

    @Column(length = 1000)
    private String description;

    @Column(name = "match_type", nullable = false, length = 8)
    private String matchType = "AND";

    @Column(nullable = false, length = 32)
    private String status = "ACTIVE";
}
