package com.opspulse.api.repository;

import com.opspulse.api.model.IntegrationEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.UUID;

public interface IntegrationEventRepository extends JpaRepository<IntegrationEvent, UUID> {

    @Query(value = """
            SELECT COUNT(*)
            FROM integration_events e
            WHERE e.service_id = :serviceId
              AND e.occurred_at >= NOW() - make_interval(mins => :windowMinutes)
              AND (
                    e.event_type IN ('ERROR', 'TIMEOUT', 'INVALID_PAYLOAD')
                    OR (e.http_status IS NOT NULL AND e.http_status >= 400)
                  )
            """, nativeQuery = true)
    long countFailuresInWindow(
            @Param("serviceId") UUID serviceId,
            @Param("windowMinutes") int windowMinutes
    );
}
