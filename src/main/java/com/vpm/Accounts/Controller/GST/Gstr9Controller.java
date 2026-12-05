package com.vpm.Accounts.Controller.GST;


import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.vpm.Accounts.DTO.GST.ReportDtos.AnnualDraft;
import com.vpm.Accounts.Service.GST.GSTAdvancedReportService;

@RestController
@RequestMapping("/api/tax/reports")
public class Gstr9Controller {
    private final GSTAdvancedReportService reports;

    public Gstr9Controller(GSTAdvancedReportService reports) {
        this.reports = reports;
    }

    // This endpoint returns an accounting working draft, NOT a statutory GSTR-9 filing.
    // Authorization and tenant isolation must be enforced by existing Spring Security and @TenantId setup.
    @GetMapping("/gstr9-working")
    public ResponseEntity<AnnualDraft> getWorkingDraft(@RequestParam int startYear,
                                                       @RequestParam(required = false) Long registrationId) {
        return ResponseEntity.ok(reports.annualDraft(startYear, registrationId));
    }
}
