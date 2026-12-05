package com.vpm.Accounts.Controller.GST;

import java.time.LocalDate;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.vpm.Accounts.DTO.GST.ReportDtos.AnnualDraft;
import com.vpm.Accounts.DTO.GST.ReportDtos.GroupRow;
import com.vpm.Accounts.DTO.GST.ReportDtos.GstSummary;
import com.vpm.Accounts.DTO.GST.ReportDtos.RateRow;
import com.vpm.Accounts.Service.GST.GSTAdvancedReportService;

@RestController
@RequestMapping("/api/tax/reports")
public class GSTAdvancedReportController {

    private final GSTAdvancedReportService service;

    public GSTAdvancedReportController(
            GSTAdvancedReportService service) {
        this.service = service;
    }

    @GetMapping("/gst-summary")
    public GstSummary gstSummary(
            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate from,

            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate to,
            @RequestParam(required = false) Long registrationId) {

        return service.gstSummary(from, to, registrationId);
    }

    @GetMapping("/hsn-sac-sales")
    public List<GroupRow> hsnSacSales(
            @RequestParam LocalDate from,
            @RequestParam LocalDate to,
            @RequestParam(defaultValue = "ALL") String type,
            @RequestParam(required = false) Long registrationId) {
        return service.salesByCode(from, to, type, registrationId);
    }

    @GetMapping("/gst-rates")
    public List<RateRow> gstRates(
            @RequestParam LocalDate from,
            @RequestParam LocalDate to,
            @RequestParam(required = false) Long registrationId) {

        return service.gstRateReport(from, to, registrationId);
    }

    @GetMapping("/purchase-register")
    public Object purchaseRegister(
            @RequestParam LocalDate from,
            @RequestParam LocalDate to,
            @RequestParam(required = false) Long registrationId) {

        return service.invoices(from, to, registrationId).stream()
                .filter(invoice -> "PURCHASE".equalsIgnoreCase(
                        invoice.getTransactionType()))
                .map(invoice -> java.util.Map.of(
                        "invoiceNumber", invoice.getInvoiceNumber(),
                        "invoiceDate", invoice.getInvoiceDate(),
                        "taxableAmount",
                        invoice.getTaxableAmount() == null
                                ? java.math.BigDecimal.ZERO
                                : invoice.getTaxableAmount(),
                        "totalTax",
                        invoice.getTotalTax() == null
                                ? java.math.BigDecimal.ZERO
                                : invoice.getTotalTax()
                ))
                .toList();
    }

    @GetMapping("/gstr9")
    public AnnualDraft gstr9(
            @RequestParam int startYear,
            @RequestParam(required=false) Long registrationId) {

        return service.annualDraft(startYear,registrationId);
    }
}
