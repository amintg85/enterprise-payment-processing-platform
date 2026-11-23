package com.payplatform.admin.api;

import com.payplatform.admin.service.MerchantReportService;
import com.payplatform.admin.service.MerchantReportService.MerchantReport;
import com.payplatform.core.security.CurrentActor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/reports")
@Tag(name = "Reports", description = "Merchant settlement-style summaries")
public class ReportController {

    private final MerchantReportService reports;
    private final CurrentActor actor;

    public ReportController(MerchantReportService reports, CurrentActor actor) {
        this.reports = reports;
        this.actor = actor;
    }

    @GetMapping("/merchants/{merchantId}/summary")
    @Operation(summary = "Payment counts and captured/refunded/fee/net totals per currency for [from, to)")
    public MerchantReport summary(@PathVariable UUID merchantId,
                                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        UUID scope = actor.merchantScopeForRead(merchantId);
        return reports.summary(scope, from, to);
    }
}
