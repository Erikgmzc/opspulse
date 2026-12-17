package com.opspulse.api.controller;

import com.opspulse.api.dto.OpsDtos.*;
import com.opspulse.api.model.IncidentSeverity;
import com.opspulse.api.model.IncidentStatus;
import com.opspulse.api.service.OpsPulseService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class OpsPulseController {

    private final OpsPulseService opsPulseService;

    public OpsPulseController(OpsPulseService opsPulseService) {
        this.opsPulseService = opsPulseService;
    }

    @GetMapping("/services")
    public List<ServiceResponse> listServices() {
        return opsPulseService.listServices();
    }

    @GetMapping("/services/metrics")
    public List<ServiceErrorRateView> getServiceMetrics() {
        return opsPulseService.getServiceErrorRates();
    }

    @PostMapping("/events")
    public ResponseEntity<IngestEventResponse> ingestEvent(
            @Valid @RequestBody IngestEventRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        IngestEventResponse response = opsPulseService.ingestEvent(request, jwt.getSubject());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/incidents")
    public List<IncidentResponse> listIncidents(
            @RequestParam(required = false) IncidentStatus status,
            @RequestParam(required = false) IncidentSeverity severity,
            @RequestParam(required = false) String serviceCode
    ) {
        return opsPulseService.listIncidents(status, severity, serviceCode);
    }

    @GetMapping("/incidents/summary")
    public List<OpenIncidentSummaryView> getIncidentsSummary() {
        return opsPulseService.getOpenIncidentsSummary();
    }

    @GetMapping("/incidents/{ticketCode}")
    public IncidentResponse getIncident(@PathVariable String ticketCode) {
        return opsPulseService.getIncident(ticketCode);
    }

    @PatchMapping("/incidents/{ticketCode}")
    public IncidentResponse updateIncident(
            @PathVariable String ticketCode,
            @Valid @RequestBody UpdateIncidentRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return opsPulseService.updateIncident(ticketCode, request, jwt.getSubject());
    }

    @GetMapping("/incidents/{ticketCode}/audit")
    public List<AuditLogResponse> getIncidentAudit(@PathVariable String ticketCode) {
        return opsPulseService.getIncidentAudit(ticketCode);
    }
}
