package com.opspulse.api.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "services")
public class MonitoredService {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true, length = 50)
    private String code;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(columnDefinition = "text")
    private String description;

    @Column(name = "endpoint_url", length = 255)
    private String endpointUrl;

    @Column(name = "error_threshold", nullable = false)
    private int errorThreshold = 3;

    @Column(name = "window_minutes", nullable = false)
    private int windowMinutes = 10;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    public UUID getId() { return id; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public String getEndpointUrl() { return endpointUrl; }
    public int getErrorThreshold() { return errorThreshold; }
    public int getWindowMinutes() { return windowMinutes; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
}
