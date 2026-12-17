package com.opspulse.api.repository;

import com.opspulse.api.model.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface AuditLogRepository extends JpaRepository<AuditLog, UUID> {
    List<AuditLog> findAllByIncidentIdOrderByCreatedAtDesc(UUID incidentId);
}
