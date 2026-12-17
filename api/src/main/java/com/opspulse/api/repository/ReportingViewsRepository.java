package com.opspulse.api.repository;

import com.opspulse.api.dto.OpsDtos.OpenIncidentSummaryView;
import com.opspulse.api.dto.OpsDtos.ServiceErrorRateView;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

@Repository
public class ReportingViewsRepository {

    private final JdbcTemplate jdbcTemplate;

    public ReportingViewsRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<ServiceErrorRateView> findServiceErrorRates() {
        String sql = """
                SELECT service_code, service_name, total_events_24h, failed_events_24h,
                       error_rate_pct, avg_latency_ms, last_event_at
                FROM v_service_error_rate
                """;
        return jdbcTemplate.query(sql, (rs, rowNum) -> {
            Timestamp lastEventTs = rs.getTimestamp("last_event_at");
            Instant lastEventAt = lastEventTs != null ? lastEventTs.toInstant() : null;
            return new ServiceErrorRateView(
                    rs.getString("service_code"),
                    rs.getString("service_name"),
                    rs.getLong("total_events_24h"),
                    rs.getLong("failed_events_24h"),
                    rs.getBigDecimal("error_rate_pct"),
                    rs.getBigDecimal("avg_latency_ms"),
                    lastEventAt
            );
        });
    }

    public List<OpenIncidentSummaryView> findOpenIncidentsSummary() {
        String sql = """
                SELECT service_code, service_name, severity, status,
                       total_incidents, oldest_opened_at, avg_age_minutes
                FROM v_open_incidents_summary
                """;
        return jdbcTemplate.query(sql, (rs, rowNum) -> {
            Timestamp oldestTs = rs.getTimestamp("oldest_opened_at");
            Instant oldestOpenedAt = oldestTs != null ? oldestTs.toInstant() : null;
            return new OpenIncidentSummaryView(
                    rs.getString("service_code"),
                    rs.getString("service_name"),
                    rs.getString("severity"),
                    rs.getString("status"),
                    rs.getLong("total_incidents"),
                    oldestOpenedAt,
                    rs.getBigDecimal("avg_age_minutes")
            );
        });
    }
}
