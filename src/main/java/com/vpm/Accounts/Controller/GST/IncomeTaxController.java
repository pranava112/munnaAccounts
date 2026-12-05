package com.vpm.Accounts.Controller.GST;

import com.vpm.Accounts.Entity.GST.Form26ASLine;
import com.vpm.Accounts.Entity.GST.IncomeTaxPayment;
import com.vpm.Accounts.Service.GST.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** NEW: income-tax, TDS-engine, 26AS, advance-tax endpoints. Secure with your role checks. */
@RestController
@RequestMapping("/api/tax/income")
public class IncomeTaxController {
    public record TdsSuggestRequest(String section, String partyName, String partyPan, String partyCategory, BigDecimal amount, LocalDate date) {}

    private final IncomeTaxService income;
    private final TdsEngineService tdsEngine;
    private final Form26ASService as26;
    private final AdvanceTaxService advance;

    public IncomeTaxController(IncomeTaxService income, TdsEngineService tdsEngine, Form26ASService as26, AdvanceTaxService advance) {
        this.income = income; this.tdsEngine = tdsEngine; this.as26 = as26; this.advance = advance;
    }

    @PostMapping("/compute")
    public IncomeTaxService.Computation compute(@RequestBody IncomeTaxService.ComputationRequest r) { return income.compute(r); }

    @PostMapping("/depreciation")
    public IncomeTaxService.DepreciationReport depreciation(@RequestBody List<IncomeTaxService.BlockInput> blocks) { return income.depreciation(blocks); }

    @GetMapping("/itr-form")
    public IncomeTaxService.FormInfo itrForm(@RequestParam String entityType, @RequestParam(defaultValue = "false") boolean presumptive,
            @RequestParam(defaultValue = "ITA_1961") String lawVersion) {
        return income.itrForm(entityType, presumptive, lawVersion);
    }

    @GetMapping("/audit-indicator")
    public IncomeTaxService.AuditIndicator audit(@RequestParam BigDecimal turnover, @RequestParam(defaultValue = "false") boolean profession,
            @RequestParam(defaultValue = "100") BigDecimal cashReceiptPercent, @RequestParam(defaultValue = "100") BigDecimal cashPaymentPercent,
            @RequestParam(defaultValue = "false") boolean presumptiveOptOut, @RequestParam(defaultValue = "ITA_1961") String lawVersion) {
        return income.taxAuditIndicator(turnover, profession, cashReceiptPercent, cashPaymentPercent, presumptiveOptOut, lawVersion);
    }

    @PostMapping("/tds-suggest")
    public TdsEngineService.Suggestion suggest(@RequestBody TdsSuggestRequest r) {
        return tdsEngine.suggest(r.section(), r.partyName(), r.partyPan(), r.partyCategory(), r.amount(), r.date());
    }

    @GetMapping("/advance-tax")
    public AdvanceTaxService.Schedule advanceTax(@RequestParam int fyStart, @RequestParam BigDecimal estimatedTax,
            @RequestParam(defaultValue = "false") boolean presumptive) {
        return advance.schedule(fyStart, estimatedTax, presumptive);
    }

    @PostMapping("/payments")
    public IncomeTaxPayment addPayment(@RequestBody IncomeTaxPayment p) { return advance.record(p); }

    @GetMapping("/payments")
    public List<IncomeTaxPayment> payments(@RequestParam int fyStart) { return advance.list(fyStart); }

    @PostMapping("/26as/import")
    public Map<String, Object> import26as(@RequestParam int fyStart, @RequestBody List<Form26ASLine> rows) {
        return Map.of("imported", as26.importLines(fyStart, rows));
    }

    @GetMapping("/26as/reconcile")
    public List<Form26ASService.Row> reconcile(@RequestParam int fyStart) { return as26.reconcile(fyStart); }
}