package com.whatsflow.crm.repository;

import com.whatsflow.crm.domain.FollowUpTask;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface FollowUpTaskRepository extends JpaRepository<FollowUpTask, UUID> {
    List<FollowUpTask> findByTenantIdAndDeletedFalseOrderByDueDateAsc(UUID tenantId);
}
