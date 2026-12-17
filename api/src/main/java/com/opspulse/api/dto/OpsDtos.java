package com.opspulse.api.dto;

import com.opspulse.api.model.EventType;
import com.opspulse.api.model.IncidentSeverity;
import com.opspulse.api.model.IncidentStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public final class OpsDtos {

    private OpsDtos() {}

    public record ServiceResponse(
            UUID id,
            String code,
            String name,
            String description,
            int errorThreshold,
            int windowMinutes
    ) {}

    public record ServiceErrorRateView(
            String serviceCode,
            String serviceName,
            long totalEvents24h,
            long failedEvents24h,
            BigDecimal errorRatePct,
            BigDecimal avgLatencyMs,
            Instant lastEventAt
    ) {}

    public record OpenIncidentSummaryView(
            String serviceCode,
            String serviceName,
            String severity,
            String status,
            long totalIncidents,
            Instant oldestOpenedAt,
            BigDecimal avgAgeMinutes
    ) {}

    public record IngestEventRequest(
            @NotBlank @Size(max = 50) String serviceCode,
            @NotNull EventType eventType,
            @Min(100) @Max(599) Integer httpStatus,
            @Min(0) Integer latencyMs,
            @NotBlank @Size(max = 2000) String message,
            Map<String, Object> payloadSnapshot
    ) {}

    public record IngestEventResponse(
            UUID eventId,
            String traceId,
            boolean failure,
            String incidentAction,
            String ticketCode
    ) {}

    public record IncidentResponse(
            String ticketCode,
            String serviceCode,
            String serviceName,
            String title,
            String description,
            IncidentSeverity severity,
            IncidentStatus status,
            int occurrenceCount,
            String sourceTraceId,
            String assignedToUsername,
            Instant openedAt,
            Instant updatedAt,
            Instant resolvedAt
    ) {}

    public record UpdateIncidentRequest(
            IncidentStatus status,
            IncidentSeverity severity,
            @Size(max = 60) String assignedToUsername
    ) {}

    public record AuditLogResponse(
            UUID id,
            String ticketCode,
            String actorName,
            String action,
            Map<String, Object> oldValue,
            Map<String, Object> newValue,
            String traceId,
            Instant createdAt
    ) {}

    public record ErrorResponse(
            Instant timestamp,
            int status,
            String error,
            String message,
            String traceId,
            Map<String, String> fieldErrors
    ) {}
}
