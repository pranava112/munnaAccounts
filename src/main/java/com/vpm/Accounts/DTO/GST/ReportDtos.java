// package com.vpm.Accounts.DTO.GST;

// public class ReportDtos {
    
// }


package com.vpm.Accounts.DTO.GST;

import java.math.BigDecimal;
import java.util.List;

public final class ReportDtos {

    private ReportDtos() {}

    public record TaxAmounts(
            BigDecimal taxable,
            BigDecimal cgst,
            BigDecimal sgst,
            BigDecimal igst,
            BigDecimal cess
    ) {
        public BigDecimal totalTax() {
            return cgst.add(sgst).add(igst).add(cess);
        }
    }

    public record GroupRow(
            String code,
            String description,
            BigDecimal quantity,
            TaxAmounts amounts
    ) {}

    public record GstSummary(
            TaxAmounts sales,
            TaxAmounts purchases,
            TaxAmounts salesReturns,
            TaxAmounts purchaseReturns,
            TaxAmounts netOutput,
            TaxAmounts netInput,
            String status
    ) {}

    public record RateRow(
            BigDecimal gstRate,
            String transactionType,
            TaxAmounts amounts
    ) {}

    public record AnnualDraft(
            String financialYear,
            GstSummary annualSummary,
            List<String> warnings,
            String status,
            String gstin,
            String legalName,
            Long registrationId,
            String tradeName,
            String state,
            String stateCode,
            List<AnnualTable> tables
    ) {}

    public record AnnualCell(BigDecimal amount, String text, String availability) {
        public static AnnualCell amount(BigDecimal value) {
            return new AnnualCell(value, null, "AVAILABLE");
        }

        public static AnnualCell text(String value) {
            return new AnnualCell(null, value, "AVAILABLE");
        }

        public static AnnualCell unavailable() {
            return new AnnualCell(null, null, "NOT_RECORDED");
        }
    }

    public record AnnualRow(
            String code,
            String particulars,
            List<AnnualCell> cells,
            String status,
            String note
    ) {}

    public record AnnualTable(
            String part,
            String number,
            String title,
            List<String> columns,
            List<AnnualRow> rows,
            String sourceNote
    ) {}
}
