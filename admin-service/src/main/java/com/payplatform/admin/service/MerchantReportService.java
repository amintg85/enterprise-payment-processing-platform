package com.payplatform.admin.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Aggregated payment figures per merchant and currency for a time window [from, to).
 * Net = captured - refunded - fees (fees are not returned on refunds).
 */
@Service
public class MerchantReportService {

    public record CurrencySummary(String currency, long paymentCount, Map<String, Long> countByStatus,
                                  long capturedMinor, long refundedMinor, long feesMinor, long netMinor) {
    }

    public record DailyVolume(LocalDate day, String currency, long paymentCount, long capturedMinor) {
    }

    public record MerchantReport(UUID merchantId, Instant from, Instant to, List<CurrencySummary> currencies,
                                 List<DailyVolume> daily) {
    }

    private record StatusRow(String currency, String status, long count, long captured, long refunded, long fees) {
    }

    private final JdbcTemplate jdbc;

    public MerchantReportService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public MerchantReport summary(UUID merchantId, Instant from, Instant to) {
        if (!from.isBefore(to)) {
            throw new IllegalArgumentException("'from' must be before 'to'");
        }
        List<StatusRow> rows = jdbc.query("""
                SELECT currency, status, COUNT(*),
                       COALESCE(SUM(captured_amount_minor), 0),
                       COALESCE(SUM(refunded_amount_minor), 0),
                       COALESCE(SUM(fee_minor), 0)
                FROM payments
                WHERE merchant_id = ? AND created_at >= ? AND created_at < ?
                GROUP BY currency, status
                ORDER BY currency, status
                """, (rs, i) -> new StatusRow(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getLong(4),
                rs.getLong(5), rs.getLong(6)), merchantId, Timestamp.from(from), Timestamp.from(to));

        Map<String, List<StatusRow>> byCurrency = new TreeMap<>();
        rows.forEach(r -> byCurrency.computeIfAbsent(r.currency(), c -> new java.util.ArrayList<>()).add(r));
        List<CurrencySummary> summaries = byCurrency.entrySet().stream().map(e -> {
            Map<String, Long> counts = new LinkedHashMap<>();
            long count = 0, captured = 0, refunded = 0, fees = 0;
            for (StatusRow r : e.getValue()) {
                counts.put(r.status(), r.count());
                count += r.count();
                captured += r.captured();
                refunded += r.refunded();
                fees += r.fees();
            }
            return new CurrencySummary(e.getKey(), count, counts, captured, refunded, fees, captured - refunded - fees);
        }).toList();

        List<DailyVolume> daily = jdbc.query("""
                SELECT (created_at AT TIME ZONE 'UTC')::date AS day, currency, COUNT(*), COALESCE(SUM(captured_amount_minor), 0)
                FROM payments
                WHERE merchant_id = ? AND created_at >= ? AND created_at < ?
                GROUP BY day, currency
                ORDER BY day, currency
                """, (rs, i) -> new DailyVolume(rs.getDate(1).toLocalDate(), rs.getString(2), rs.getLong(3), rs.getLong(4)),
                merchantId, Timestamp.from(from), Timestamp.from(to));

        return new MerchantReport(merchantId, from, to, summaries, daily);
    }
}
