package com.vpm.Accounts.Service.GST;

import org.springframework.stereotype.Service;

import com.vpm.Accounts.DTO.GST.TaxWithholdingReport;
import com.vpm.Accounts.Entity.GST.TdsTransaction;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Service
public class TDSService {
    public BigDecimal calculate(BigDecimal amount, BigDecimal rate) {
        if (amount == null || amount.signum() < 0) {
            throw new IllegalArgumentException("Amount must be zero or greater");
        }
        if (rate == null || rate.signum() < 0 || rate.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("Rate must be between 0 and 100");
        }
        return amount.multiply(rate).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }

    public TaxWithholdingReport report(String reportName, String type, String direction,
            LocalDate from, LocalDate to, List<TdsTransaction> transactions, int unclassifiedCount) {
        BigDecimal taxable = BigDecimal.ZERO;
        BigDecimal tax = BigDecimal.ZERO;
        BigDecimal deposited = BigDecimal.ZERO;
        List<String> warnings = new ArrayList<>();
        List<TaxWithholdingReport.Row> rows = new ArrayList<>();
        for (TdsTransaction transaction : transactions) {
            BigDecimal rowTax = zero(transaction.getTaxAmount());
            BigDecimal rowDeposited = zero(transaction.getTaxDeposited());
            BigDecimal outstanding = rowTax.subtract(rowDeposited).max(BigDecimal.ZERO);
            taxable = taxable.add(zero(transaction.getTaxableAmount()));
            tax = tax.add(rowTax);
            deposited = deposited.add(rowDeposited);

            boolean missingSection = blank(transaction.getSection());
            boolean missingPan = blank(transaction.getPartyPan());
            boolean missingTan = blank(transaction.getCollectorTan());
            boolean missingPartyCategory = blank(transaction.getPartyCategory());
            boolean payable = "PAYABLE".equals(direction) || "TCS".equals(type);
            boolean missingChallan = payable && rowDeposited.signum() > 0
                    && (transaction.getChallanDate() == null
                    || blank(transaction.getChallanBsrCode())
                    || blank(transaction.getChallanSerialNumber()));
            boolean missingCreditEvidence = "RECEIVABLE".equals(direction)
                    && rowDeposited.signum() > 0 && blank(transaction.getCreditReference());
            List<String> missing = new ArrayList<>();
            if (missingSection) missing.add("section");
            if (missingPan) missing.add("party PAN");
            if (missingTan) missing.add("collector TAN");
            if (missingPartyCategory) missing.add("party category");
            if (missingChallan) missing.add("challan details");
            if (missingCreditEvidence) missing.add("TDS certificate / credit reference");

            String rowStatus = missing.isEmpty() ? "RECORDED" : "PARTIAL";
            if (!missing.isEmpty()) {
                warnings.add("Transaction " + transaction.getReference() + " needs " + String.join(", ", missing) + ".");
            }
            rows.add(new TaxWithholdingReport.Row(
                    transaction.getId(),
                    transaction.getTransactionDate(),
                    transaction.getReference(),
                    transaction.getPartyName(),
                    transaction.getPartyPan(),
                    transaction.getPartyCategory(),
                    transaction.getSection(),
                    transaction.getCollectorTan(),
                    zero(transaction.getTaxableAmount()),
                    zero(transaction.getRate()),
                    rowTax,
                    rowDeposited,
                    outstanding,
                    transaction.getChallanDate(),
                    transaction.getChallanBsrCode(),
                    transaction.getChallanSerialNumber(),
                    transaction.getCreditReference(),
                    rowStatus));
        }

        if (unclassifiedCount > 0) {
            warnings.add(unclassifiedCount + " older TDS transaction(s) have no receivable/payable direction and are excluded from this total.");
        }
        warnings.add("Internal tax workpaper only. Verify thresholds, rates, exemptions, challans and return-period requirements against current law and official records.");
        if ("TCS".equals(type)) {
            warnings.add("Form 27EQ is an income-tax TCS statement, not a GST return. This summary is not a validated upload file or filing acknowledgement.");
        }
        String status = transactions.isEmpty()
                ? (unclassifiedCount > 0 ? "UNCLASSIFIED_RECORDS" : "NO_RECORDS")
                : (warnings.stream().anyMatch(value -> value.startsWith("Transaction ")) || unclassifiedCount > 0
                        ? "PARTIAL" : "READY_FOR_REVIEW");
        return new TaxWithholdingReport(reportName, type, direction, from, to, transactions.size(),
                unclassifiedCount, taxable, tax, deposited, tax.subtract(deposited).max(BigDecimal.ZERO),
                status, List.copyOf(warnings), List.copyOf(rows));
    }

    private BigDecimal zero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
