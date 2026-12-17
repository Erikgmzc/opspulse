package com.opspulse.api.repository;

import com.opspulse.api.model.MonitoredService;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MonitoredServiceRepository extends JpaRepository<MonitoredService, UUID> {
    Optional<MonitoredService> findByCodeAndActiveTrue(String code);
    List<MonitoredService> findAllByActiveTrueOrderByCodeAsc();
}
