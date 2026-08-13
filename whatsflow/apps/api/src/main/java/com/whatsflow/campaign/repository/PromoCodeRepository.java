package com.whatsflow.campaign.repository;

import com.whatsflow.campaign.domain.PromoCode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PromoCodeRepository extends JpaRepository<PromoCode, UUID> {
    Optional<PromoCode> findByTenantIdAndCodeIgnoreCaseAndDeletedFalse(UUID tenantId, String code);
}
