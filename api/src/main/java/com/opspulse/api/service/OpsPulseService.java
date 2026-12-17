package com.opspulse.api.service;

import com.opspulse.api.config.TraceIdFilter;
import com.opspulse.api.dto.OpsDtos.*;
import com.opspulse.api.exception.ResourceNotFoundException;
import com.opspulse.api.model.*;
import com.opspulse.api.repository.*;
import jakarta.persistence.criteria.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.*;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;

@Service
public class OpsPulseService {

    private static final Logger log = LoggerFactory.getLogger(OpsPulseService.class);

    private final MonitoredServiceRepository serviceRepository;
    private final IntegrationEventRepository eventRepository;
    private final IncidentRepository incidentRepository;
    private final AuditLogRepository auditLogRepository;
    private final AppUserRepository userRepository;
    private final ReportingViewsRepository reportingViewsRepository;
    private final MeterRegistry meterRegistry;


    public OpsPulseService(
            MonitoredServiceRepository serviceRepository,
            IntegrationEventRepository eventRepository,
            IncidentRepository incidentRepository,
            AuditLogRepository auditLogRepository,
            AppUserRepository userRepository,
            ReportingViewsRepository reportingViewsRepository,
            MeterRegistry meterRegistry
    ) {
        this.serviceRepository = serviceRepository;
        this.eventRepository = eventRepository;
        this.incidentRepository = incidentRepository;
        this.auditLogRepository = auditLogRepository;
        this.userRepository = userRepository;
        this.reportingViewsRepository = reportingViewsRepository;
        this.meterRegistry = meterRegistry;
    }

    @Transactional(readOnly = true)
    public List<ServiceResponse> listServices() {
        return serviceRepository.findAllByActiveTrueOrderByCodeAsc().stream()
                .map(s -> new ServiceResponse(
                        s.getId(),
                        s.getCode(),
                        s.getName(),
                        s.getDescription(),
                        s.getErrorThreshold(),
                        s.getWindowMinutes()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ServiceErrorRateView> getServiceErrorRates() {
        return reportingViewsRepository.findServiceErrorRates();
    }

    @Transactional(readOnly = true)
    public List<OpenIncidentSummaryView> getOpenIncidentsSummary() {
        return reportingViewsRepository.findOpenIncidentsSummary();
    }

    @Transactional
    public IngestEventResponse ingestEvent(IngestEventRequest request, String actorUsername) {
        String code = request.serviceCode().trim().toUpperCase(Locale.ROOT);
        MonitoredService service = serviceRepository.findByCodeAndActiveTrue(code)
                .orElseThrow(() -> new ResourceNotFoundException("Servicio no encontrado: " + code));

        String traceId = currentTraceId();

        IntegrationEvent event = new IntegrationEvent();
        event.setService(service);
        event.setTraceId(traceId);
        event.setEventType(request.eventType());
        event.setHttpStatus(request.httpStatus());
        event.setLatencyMs(request.latencyMs());
        event.setMessage(request.message().trim());
        event.setPayloadSnapshot(request.payloadSnapshot());
        IntegrationEvent savedEvent = eventRepository.save(event);

        boolean isFailure = request.eventType().isFailure()
                || (request.httpStatus() != null && request.httpStatus() >= 400);
                Counter.builder("opspulse.events")
                .description("Eventos de integración recibidos")
                .tag("service", code)
                .tag("event_type", request.eventType().name())
                .tag("outcome", isFailure ? "failure" : "success")
                .register(meterRegistry)
                .increment();

                if (request.latencyMs() != null) {
            Timer.builder("opspulse.integration.latency")
                    .description("Latencia de eventos de integración")
                    .tag("service", code)
                    .publishPercentileHistogram()
                    .register(meterRegistry)
                    .record(Duration.ofMillis(request.latencyMs()));
        }

        String incidentAction = "NONE";
        String ticketCode = null;

        if (isFailure) {
            AppUser actor = userRepository.findByUsername(actorUsername).orElse(null);
            Optional<Incident> activeOpt = incidentRepository
                    .findFirstByServiceIdAndStatusNotOrderByOpenedAtDesc(service.getId(), IncidentStatus.RESOLVED);

            if (activeOpt.isPresent()) {
                Incident incident = activeOpt.get();
                Map<String, Object> oldSnapshot = incidentSnapshot(incident);

                incident.setOccurrenceCount(incident.getOccurrenceCount() + 1);
                incident.setSourceTraceId(traceId);
                incident.setSeverity(escalateSeverity(
                        incident.getSeverity(),
                        incident.getOccurrenceCount(),
                        service.getErrorThreshold()
                ));
                incidentRepository.save(incident);

                writeAudit(
                        incident,
                        actor,
                        actorUsername,
                        "INCIDENT_OCCURRENCE_ADDED",
                        oldSnapshot,
                        incidentSnapshot(incident),
                        traceId
                );

                incidentAction = "UPDATED";
                ticketCode = incident.getTicketCode();
                log.warn("Incidencia {} actualizada (occurrences={}) en servicio {}", ticketCode, incident.getOccurrenceCount(), code);
            } else {
                long recentFailures = eventRepository.countFailuresInWindow(
                        service.getId(),
                        service.getWindowMinutes()
                );

                if (recentFailures >= service.getErrorThreshold()) {
                    long seq = incidentRepository.nextIncidentSequence();
                    Incident incident = new Incident();
                    incident.setTicketCode("OPS-" + seq);
                    incident.setService(service);
                    incident.setTitle(truncate("Fallos repetidos en " + service.getName() + " (" + request.eventType() + ")", 200));
                    incident.setDescription(request.message().trim());
                    incident.setSeverity(initialSeverity(request.eventType(), request.httpStatus()));
                    incident.setStatus(IncidentStatus.OPEN);
                    incident.setOccurrenceCount((int) Math.min(recentFailures, Integer.MAX_VALUE));
                    incident.setSourceTraceId(traceId);
                    Incident savedIncident = incidentRepository.save(incident);
                    Counter.builder("opspulse.incidents.opened")
                            .description("Incidencias abiertas automaticamente al superar el umbral")
                            .tag("service", code)
                            .tag("severity", savedIncident.getSeverity().name())
                            .register(meterRegistry)
                            .increment();

                    writeAudit(
                            savedIncident,
                            actor,
                            actorUsername,
                            "INCIDENT_AUTO_OPENED",
                            null,
                            incidentSnapshot(savedIncident),
                            traceId
                    );

                    incidentAction = "OPENED";
                    ticketCode = savedIncident.getTicketCode();
                    log.warn("Incidencia {} abierta automaticamente en servicio {} (failures={})", ticketCode, code, recentFailures);
                }
            }
        }

        return new IngestEventResponse(savedEvent.getId(), traceId, isFailure, incidentAction, ticketCode);
    }

    @Transactional(readOnly = true)
    public List<IncidentResponse> listIncidents(
            IncidentStatus status,
            IncidentSeverity severity,
            String serviceCode
    ) {
        Specification<Incident> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (severity != null) {
                predicates.add(cb.equal(root.get("severity"), severity));
            }
            if (serviceCode != null && !serviceCode.isBlank()) {
                predicates.add(cb.equal(
                        cb.upper(root.get("service").get("code")),
                        serviceCode.trim().toUpperCase(Locale.ROOT)
                ));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        return incidentRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "openedAt"))
                .stream()
                .map(this::toIncidentResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public IncidentResponse getIncident(String ticketCode) {
        Incident incident = findIncidentOrThrow(ticketCode);
        return toIncidentResponse(incident);
    }

    @Transactional
    public IncidentResponse updateIncident(
            String ticketCode,
            UpdateIncidentRequest request,
            String actorUsername
            
    ) {
        Incident incident = findIncidentOrThrow(ticketCode);
        Map<String, Object> oldSnapshot = incidentSnapshot(incident);
        IncidentStatus previousStatus = incident.getStatus();

        boolean changed = false;

        if (request.status() != null && request.status() != incident.getStatus()) {
            incident.setStatus(request.status());
            if (request.status() == IncidentStatus.RESOLVED) {
                if (incident.getResolvedAt() == null) {
                    incident.setResolvedAt(Instant.now());
                }
            } else {
                incident.setResolvedAt(null);
            }
            changed = true;
        }

        if (request.severity() != null && request.severity() != incident.getSeverity()) {
            incident.setSeverity(request.severity());
            changed = true;
        }

        if (request.assignedToUsername() != null && !request.assignedToUsername().isBlank()) {
            AppUser assignee = userRepository.findByUsername(request.assignedToUsername().trim())
                    .orElseThrow(() -> new ResourceNotFoundException("Usuario asignado no encontrado: " + request.assignedToUsername()));
            incident.setAssignedTo(assignee);
            changed = true;
        }

        if (changed) {
            incident = incidentRepository.save(incident);
            if (incident.getStatus() != previousStatus) {
            Counter.builder("opspulse.incidents.status_change")
                    .description("Cambios manuales de estado en incidencias")
                    .tag("service", incident.getService().getCode())
                    .tag("from", previousStatus.name())
                    .tag("to", incident.getStatus().name())
                    .register(meterRegistry)
                    .increment();
            }
            AppUser actor = userRepository.findByUsername(actorUsername).orElse(null);
            writeAudit(
                    incident,
                    actor,
                    actorUsername,
                    "INCIDENT_UPDATED",
                    oldSnapshot,
                    incidentSnapshot(incident),
                    currentTraceId()
            );
        }

        return toIncidentResponse(incident);
    }

    @Transactional(readOnly = true)
    public List<AuditLogResponse> getIncidentAudit(String ticketCode) {
        Incident incident = findIncidentOrThrow(ticketCode);
        return auditLogRepository.findAllByIncidentIdOrderByCreatedAtDesc(incident.getId()).stream()
                .map(a -> new AuditLogResponse(
                        a.getId(),
                        incident.getTicketCode(),
                        a.getActorName(),
                        a.getAction(),
                        a.getOldValue(),
                        a.getNewValue(),
                        a.getTraceId(),
                        a.getCreatedAt()
                ))
                .toList();
    }

    private Incident findIncidentOrThrow(String ticketCode) {
        return incidentRepository.findByTicketCodeIgnoreCase(ticketCode.trim())
                .orElseThrow(() -> new ResourceNotFoundException("Incidencia no encontrada: " + ticketCode));
    }

    private IncidentSeverity initialSeverity(EventType type, Integer httpStatus) {
        if (type == EventType.TIMEOUT || (httpStatus != null && httpStatus >= 500)) {
            return IncidentSeverity.HIGH;
        }
        return IncidentSeverity.MEDIUM;
    }

    private IncidentSeverity escalateSeverity(IncidentSeverity current, int count, int threshold) {
        if (count >= threshold * 3) {
            return IncidentSeverity.CRITICAL;
        }
        if (count >= threshold * 2 && (current == IncidentSeverity.LOW || current == IncidentSeverity.MEDIUM)) {
            return IncidentSeverity.HIGH;
        }
        return current;
    }

    private void writeAudit(
            Incident incident,
            AppUser actor,
            String actorName,
            String action,
            Map<String, Object> oldValue,
            Map<String, Object> newValue,
            String traceId
    ) {
        AuditLog audit = new AuditLog();
        audit.setIncident(incident);
        audit.setActorUser(actor);
        audit.setActorName(actorName);
        audit.setAction(action);
        audit.setOldValue(oldValue);
        audit.setNewValue(newValue);
        audit.setTraceId(traceId);
        auditLogRepository.save(audit);
    }

    private Map<String, Object> incidentSnapshot(Incident incident) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("status", incident.getStatus().name());
        map.put("severity", incident.getSeverity().name());
        map.put("occurrenceCount", incident.getOccurrenceCount());
        map.put("assignedTo", incident.getAssignedTo() != null ? incident.getAssignedTo().getUsername() : null);
        map.put("resolvedAt", incident.getResolvedAt() != null ? incident.getResolvedAt().toString() : null);
        return map;
    }

    private IncidentResponse toIncidentResponse(Incident i) {
        return new IncidentResponse(
                i.getTicketCode(),
                i.getService().getCode(),
                i.getService().getName(),
                i.getTitle(),
                i.getDescription(),
                i.getSeverity(),
                i.getStatus(),
                i.getOccurrenceCount(),
                i.getSourceTraceId(),
                i.getAssignedTo() != null ? i.getAssignedTo().getUsername() : null,
                i.getOpenedAt(),
                i.getUpdatedAt(),
                i.getResolvedAt()
        );
    }

    private String currentTraceId() {
        String traceId = MDC.get(TraceIdFilter.MDC_KEY);
        return traceId != null ? traceId : UUID.randomUUID().toString();
    }

    private String truncate(String text, int maxLength) {
        return text.length() <= maxLength ? text : text.substring(0, maxLength - 3) + "...";
    }
}
