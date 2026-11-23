package com.payplatform.ledger.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Verifies internal ledger invariants:
 * <ol>
 *   <li>Every account's stored balance equals the sum of its entries (detects lost updates).</li>
 *   <li>Every journal is balanced (debits equal credits).</li>
 *   <li>Balances of all accounts in a currency sum to zero.</li>
 * </ol>
 */
@Service
public class LedgerIntegrityService {

    public record LedgerDiscrepancy(String check, String reference, String detail) {
    }

    private final JdbcTemplate jdbc;

    public LedgerIntegrityService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public List<LedgerDiscrepancy> verify() {
        List<LedgerDiscrepancy> findings = new ArrayList<>();
        findings.addAll(jdbc.query("""
                SELECT a.id, a.balance_minor,
                       COALESCE(SUM(CASE WHEN e.direction = 'CREDIT' THEN e.amount_minor ELSE -e.amount_minor END), 0) AS computed
                FROM ledger_accounts a
                LEFT JOIN ledger_entries e ON e.account_id = a.id
                GROUP BY a.id, a.balance_minor
                HAVING a.balance_minor <> COALESCE(SUM(CASE WHEN e.direction = 'CREDIT' THEN e.amount_minor ELSE -e.amount_minor END), 0)
                """, (rs, i) -> new LedgerDiscrepancy("ACCOUNT_BALANCE_DRIFT", rs.getString(1),
                "stored=" + rs.getLong(2) + " computed=" + rs.getLong(3))));
        findings.addAll(jdbc.query("""
                SELECT j.id,
                       SUM(CASE WHEN e.direction = 'DEBIT' THEN e.amount_minor ELSE 0 END) AS debits,
                       SUM(CASE WHEN e.direction = 'CREDIT' THEN e.amount_minor ELSE 0 END) AS credits
                FROM journal_entries j
                JOIN ledger_entries e ON e.journal_id = j.id
                GROUP BY j.id
                HAVING SUM(CASE WHEN e.direction = 'DEBIT' THEN e.amount_minor ELSE 0 END)
                    <> SUM(CASE WHEN e.direction = 'CREDIT' THEN e.amount_minor ELSE 0 END)
                """, (rs, i) -> new LedgerDiscrepancy("UNBALANCED_JOURNAL", rs.getString(1),
                "debits=" + rs.getLong(2) + " credits=" + rs.getLong(3))));
        findings.addAll(jdbc.query("""
                SELECT currency, SUM(balance_minor) FROM ledger_accounts
                GROUP BY currency HAVING SUM(balance_minor) <> 0
                """, (rs, i) -> new LedgerDiscrepancy("NON_ZERO_CURRENCY_TOTAL", rs.getString(1),
                "sum=" + rs.getLong(2))));
        return findings;
    }
}
