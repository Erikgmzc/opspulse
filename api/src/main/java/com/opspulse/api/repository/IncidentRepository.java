package com.opspulse.api.repository;

import com.opspulse.api.model.Incident;
import com.opspulse.api.model.IncidentStatus;
import com.opspulse.api.model.IncidentSeverity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IncidentRepository extends JpaRepository<Incident, UUID>, JpaSpecificationExecutor<Incident> {

    Optional<Incident> findByTicketCodeIgnoreCase(String ticketCode);
    long countByStatusNot(IncidentStatus status);

    Optional<Incident> findFirstByServiceIdAndStatusNotOrderByOpenedAtDesc(
            UUID serviceId,
            IncidentStatus excludedStatus
    );

    @Query(value = "SELECT nextval('incident_number_seq')", nativeQuery = true)
    Long nextIncidentSequence();

    interface ActiveIncidentCount {
        String getServiceCode();
        IncidentSeverity getSeverity();
        long getTotal();
    }

    @Query("""
        SELECT i.service.code AS serviceCode, i.severity AS severity, COUNT(i) AS total
        FROM Incident i
        WHERE i.status <> :excludedStatus
        GROUP BY i.service.code, i.severity
        """)
    List<ActiveIncidentCount> countActiveGroupedByServiceAndSeverity(@Param("excludedStatus") IncidentStatus excludedStatus);

}
