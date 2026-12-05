package com.vpm.Accounts.Controller.GST;

import com.vpm.Accounts.Service.GST.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** NEW endpoints for GST reports. Add @PreAuthorize / role checks consistent with your SecurityConfig. */
@RestController
@RequestMapping("/api/tax/reports")
public class GstAnalysisController {
    private static final String DRAFT = "DRAFT-WORKING-FILE: validate in the GST offline tool/portal before filing";
    private final Gstr1DetailedService gstr1;
    private final GstJsonExportService json;
    private final GstAnalysisReportService analysis;

    public GstAnalysisController(Gstr1DetailedService gstr1, GstJsonExportService json, GstAnalysisReportService analysis) {
        this.gstr1 = gstr1; this.json = json; this.analysis = analysis;
    }

    @GetMapping("/gstr1-detailed")
    public Gstr1DetailedService.Report gstr1Detailed(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long registrationId) {
        return gstr1.build(from, to, registrationId);
    }

    @GetMapping("/gstr1-json")
    public ResponseEntity<Map<String, Object>> gstr1Json(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long registrationId) {
        return ResponseEntity.ok().header("X-Draft-Notice", DRAFT).body(json.gstr1Json(from, to, registrationId));
    }

    @GetMapping("/gstr3b-json")
    public ResponseEntity<Map<String, Object>> gstr3bJson(@RequestParam String period, @RequestParam(required = false) Long registrationId) {
        return ResponseEntity.ok().header("X-Draft-Notice", DRAFT).body(json.gstr3bJson(period, registrationId));
    }

    @GetMapping("/itc-by-supplier")
    public GstAnalysisReportService.Itc2bReport itcBySupplier(@RequestParam String period, @RequestParam(required = false) Long registrationId) {
        return analysis.itcBySupplier(period, registrationId);
    }

    @GetMapping("/rcm-register")
    public GstAnalysisReportService.RcmReport rcm(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long registrationId) {
        return analysis.rcmRegister(from, to, registrationId);
    }

    @GetMapping("/gst-liability-register")
    public GstAnalysisReportService.LiabilityRegister liability(@RequestParam int startYear, @RequestParam(required = false) Long registrationId) {
        return analysis.liabilityRegister(startYear, registrationId);
    }

    @GetMapping("/gstr1-vs-books")
    public List<GstAnalysisReportService.Comparison> gstr1VsBooks(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long registrationId) {
        return analysis.gstr1VsBooks(from, to, registrationId);
    }

    @GetMapping("/gstr3b-vs-books")
    public List<GstAnalysisReportService.Comparison> gstr3bVsBooks(@RequestParam String period, @RequestParam(required = false) Long registrationId) {
        return analysis.gstr3bVsBooks(period, registrationId);
    }

    @GetMapping("/compliance-dashboard")
    public Map<String, Object> dashboard(@RequestParam String period, @RequestParam(required = false) Long registrationId) {
        return analysis.dashboard(period, registrationId);
    }
}
