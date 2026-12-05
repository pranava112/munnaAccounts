package com.vpm.Accounts.DTO.GST;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record TaxWithholdingReport(
        String reportName,
        String type,
        String direction,
        LocalDate from,
        LocalDate to,
        int transactionCount,
        int unclassifiedCount,
        BigDecimal taxableAmount,
        BigDecimal taxAmount,
        BigDecimal taxDeposited,
        BigDecimal outstanding,
        String status,
        List<String> warnings,
        List<Row> rows
) {
    public record Row(
            Long id,
            LocalDate transactionDate,
            String reference,
            String partyName,
            String partyPan,
            String partyCategory,
            String section,
            String collectorTan,
            BigDecimal taxableAmount,
            BigDecimal rate,
            BigDecimal taxAmount,
            BigDecimal taxDeposited,
            BigDecimal outstanding,
            LocalDate challanDate,
            String challanBsrCode,
            String challanSerialNumber,
            String creditReference,
            String status
    ) {}
}
