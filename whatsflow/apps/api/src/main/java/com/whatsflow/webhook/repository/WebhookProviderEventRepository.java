package com.whatsflow.webhook.repository;

import com.whatsflow.webhook.domain.WebhookProviderEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface WebhookProviderEventRepository extends JpaRepository<WebhookProviderEvent, UUID> {
    Optional<WebhookProviderEvent> findByProviderEventIdAndDeletedFalse(String providerEventId);

    boolean existsByProviderEventIdAndDeletedFalse(String providerEventId);
}
