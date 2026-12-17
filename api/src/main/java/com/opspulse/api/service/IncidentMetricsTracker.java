package com.opspulse.api.service;

import com.opspulse.api.model.IncidentSeverity;
import com.opspulse.api.model.IncidentStatus;
import com.opspulse.api.model.MonitoredService;
import com.opspulse.api.repository.IncidentRepository;
import com.opspulse.api.repository.IncidentRepository.ActiveIncidentCount;
import com.opspulse.api.repository.MonitoredServiceRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class IncidentMetricsTracker {

    private static final Logger log = LoggerFactory.getLogger(IncidentMetricsTracker.class);

    private record GaugeKey(String service, IncidentSeverity severity) {}

    private final IncidentRepository incidentRepository;
    private final MonitoredServiceRepository serviceRepository;
    private final MeterRegistry meterRegistry;
    private final Map<GaugeKey, AtomicLong> gauges = new ConcurrentHashMap<>();

    public IncidentMetricsTracker(
            IncidentRepository incidentRepository,
            MonitoredServiceRepository serviceRepository,
            MeterRegistry meterRegistry
    ) {
        this.incidentRepository = incidentRepository;
        this.serviceRepository = serviceRepository;
        this.meterRegistry = meterRegistry;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        refresh();
    }

    @Scheduled(fixedDelay = 5_000, initialDelay = 5_000)
    public synchronized void refresh() {
        try {
            List<MonitoredService> activeServices = serviceRepository.findAllByActiveTrueOrderByCodeAsc();
            List<ActiveIncidentCount> groupedCounts =
                    incidentRepository.countActiveGroupedByServiceAndSeverity(IncidentStatus.RESOLVED);

            Map<GaugeKey, Long> latestCounts = new HashMap<>();
            for (ActiveIncidentCount row : groupedCounts) {
                GaugeKey key = new GaugeKey(row.getServiceCode(), row.getSeverity());
                latestCounts.put(key, row.getTotal());
                registerIfAbsent(key);
            }

            for (MonitoredService service : activeServices) {
                for (IncidentSeverity severity : IncidentSeverity.values()) {
                    registerIfAbsent(new GaugeKey(service.getCode(), severity));
                }
            }

            gauges.forEach((key, atomicValue) ->
                    atomicValue.set(latestCounts.getOrDefault(key, 0L))
            );
        } catch (Exception ex) {
            log.warn("No se pudieron actualizar las metricas de incidencias activas", ex);
        }
    }

    private void registerIfAbsent(GaugeKey key) {
        gauges.computeIfAbsent(key, k -> {
            AtomicLong value = new AtomicLong(0L);
            Gauge.builder("opspulse.incidents.active", value, AtomicLong::get)
                    .description("Incidencias activas no resueltas por servicio y severidad")
                    .tag("service", k.service())
                    .tag("severity", k.severity().name())
                    .register(meterRegistry);
            return value;
        });
    }
}