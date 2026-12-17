package com.opspulse.api.service;

import com.opspulse.api.model.IncidentSeverity;
import com.opspulse.api.model.IncidentStatus;
import com.opspulse.api.model.MonitoredService;
import com.opspulse.api.repository.IncidentRepository;
import com.opspulse.api.repository.IncidentRepository.ActiveIncidentCount;
import com.opspulse.api.repository.MonitoredServiceRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IncidentMetricsTrackerTest {

    private MonitoredService mockService(String code) {
        MonitoredService service = mock(MonitoredService.class);
        when(service.getCode()).thenReturn(code);
        return service;
    }

    private ActiveIncidentCount mockCount(String serviceCode, IncidentSeverity severity, long total) {
        ActiveIncidentCount count = mock(ActiveIncidentCount.class);
        when(count.getServiceCode()).thenReturn(serviceCode);
        when(count.getSeverity()).thenReturn(severity);
        when(count.getTotal()).thenReturn(total);
        return count;
    }

    @Test
    void refreshRegistersAllServiceSeverityCombinationsAndUpdatesCounts() {
        IncidentRepository incidentRepo = mock(IncidentRepository.class);
        MonitoredServiceRepository serviceRepo = mock(MonitoredServiceRepository.class);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();

        MonitoredService bookingService = mockService("BOOKING_SYNC");
        MonitoredService paymentService = mockService("PAYMENT_GW");
        ActiveIncidentCount bookingCritical = mockCount("BOOKING_SYNC", IncidentSeverity.CRITICAL, 2L);

        when(serviceRepo.findAllByActiveTrueOrderByCodeAsc())
                .thenReturn(List.of(bookingService, paymentService));
        when(incidentRepo.countActiveGroupedByServiceAndSeverity(IncidentStatus.RESOLVED))
                .thenReturn(List.of(bookingCritical));

        IncidentMetricsTracker tracker = new IncidentMetricsTracker(incidentRepo, serviceRepo, registry);
        tracker.refresh();

        int expectedSeries = 2 * IncidentSeverity.values().length;
        assertEquals(expectedSeries, registry.find("opspulse.incidents.active").gauges().size());
        assertEquals(
                2.0,
                registry.get("opspulse.incidents.active")
                        .tag("service", "BOOKING_SYNC")
                        .tag("severity", "CRITICAL")
                        .gauge()
                        .value()
        );
        assertEquals(
                0.0,
                registry.get("opspulse.incidents.active")
                        .tag("service", "PAYMENT_GW")
                        .tag("severity", "CRITICAL")
                        .gauge()
                        .value()
        );
    }

    @Test
    void refreshResetsGaugeToZeroWhenIncidentsAreResolved() {
        IncidentRepository incidentRepo = mock(IncidentRepository.class);
        MonitoredServiceRepository serviceRepo = mock(MonitoredServiceRepository.class);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();

        MonitoredService bookingService = mockService("BOOKING_SYNC");
        ActiveIncidentCount bookingHigh = mockCount("BOOKING_SYNC", IncidentSeverity.HIGH, 3L);

        when(serviceRepo.findAllByActiveTrueOrderByCodeAsc())
                .thenReturn(List.of(bookingService));
        when(incidentRepo.countActiveGroupedByServiceAndSeverity(IncidentStatus.RESOLVED))
                .thenReturn(List.of(bookingHigh))
                .thenReturn(List.of());

        IncidentMetricsTracker tracker = new IncidentMetricsTracker(incidentRepo, serviceRepo, registry);
        tracker.refresh();
        tracker.refresh();

        assertEquals(
                0.0,
                registry.get("opspulse.incidents.active")
                        .tag("service", "BOOKING_SYNC")
                        .tag("severity", "HIGH")
                        .gauge()
                        .value()
        );
    }

    @Test
    void refreshKeepsPreviousValueWhenRepositoryFails() {
        IncidentRepository incidentRepo = mock(IncidentRepository.class);
        MonitoredServiceRepository serviceRepo = mock(MonitoredServiceRepository.class);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();

        MonitoredService bookingService = mockService("BOOKING_SYNC");
        ActiveIncidentCount bookingCritical = mockCount("BOOKING_SYNC", IncidentSeverity.CRITICAL, 1L);

        when(serviceRepo.findAllByActiveTrueOrderByCodeAsc())
                .thenReturn(List.of(bookingService));
        when(incidentRepo.countActiveGroupedByServiceAndSeverity(IncidentStatus.RESOLVED))
                .thenReturn(List.of(bookingCritical))
                .thenThrow(new RuntimeException("DB unavailable"));

        IncidentMetricsTracker tracker = new IncidentMetricsTracker(incidentRepo, serviceRepo, registry);
        tracker.refresh();
        assertDoesNotThrow(tracker::refresh);

        assertEquals(
                1.0,
                registry.get("opspulse.incidents.active")
                        .tag("service", "BOOKING_SYNC")
                        .tag("severity", "CRITICAL")
                        .gauge()
                        .value()
        );
    }
}