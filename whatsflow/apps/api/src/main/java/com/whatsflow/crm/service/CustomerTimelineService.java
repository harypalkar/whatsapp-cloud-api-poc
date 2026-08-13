package com.whatsflow.crm.service;

import com.whatsflow.crm.domain.CustomerTimelineEvent;
import com.whatsflow.crm.repository.CustomerTimelineRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class CustomerTimelineService {

    private final CustomerTimelineRepository repo;

    public CustomerTimelineService(CustomerTimelineRepository repo) {
        this.repo = repo;
    }

    @Transactional
    public CustomerTimelineEvent record(UUID tenantId, UUID customerId, String eventType,
                                        UUID referenceId, String description) {
        CustomerTimelineEvent e = new CustomerTimelineEvent();
        e.setTenantId(tenantId);
        e.setCustomerId(customerId);
        e.setEventType(eventType);
        e.setEventReferenceId(referenceId);
        e.setEventDescription(description);
        return repo.save(e);
    }

    public List<CustomerTimelineEvent> list(UUID tenantId, UUID customerId) {
        return repo.findByTenantIdAndCustomerIdAndDeletedFalseOrderByCreatedDateDesc(tenantId, customerId);
    }
}
