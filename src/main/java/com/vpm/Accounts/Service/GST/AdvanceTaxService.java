package com.vpm.Accounts.Service.GST;

import com.vpm.Accounts.Entity.GST.IncomeTaxPayment;
import com.vpm.Accounts.Entity.GST.TdsTransaction;
import com.vpm.Accounts.Repository.GST.IncomeTaxPaymentRepository;
import com.vpm.Accounts.Repository.GST.TdsTransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * NEW: advance-tax schedule + challan register. Installment percentages and due dates are the
 * long-standing 15/45/75/100 (15 Jun, 15 Sep, 15 Dec, 15 Mar) and 100% by 15 Mar for presumptive
 * taxpayers. Confirm them (and the interest sections) for Tax Year 2026-27 under the Income-tax Act, 2025.
 */
@Service
@Transactional(readOnly = true)
public class AdvanceTaxService {
    private static final BigDecimal MIN_LIABILITY = new BigDecimal("10000");
    private final IncomeTaxPaymentRepository payments;
    private final TdsTransactionRepository tds;

    public AdvanceTaxService(IncomeTaxPaymentRepository payments, TdsTransactionRepository tds) { this.payments = payments; this.tds = tds; }

    public record Installment(LocalDate dueDate, int cumulativePercent, BigDecimal requiredCumulative, BigDecimal paidCumulative,
            BigDecimal shortfall, BigDecimal estimatedInterest) {}
    public record Schedule(int fyStart, BigDecimal estimatedTax, BigDecimal tdsCredit, BigDecimal netLiability,
            boolean advanceTaxApplicable, List<Installment> installments, BigDecimal advancePaid,
            BigDecimal selfAssessmentPayable, List<String> notes) {}

    public Schedule schedule(int fyStart, BigDecimal estimatedTax, boolean presumptive) {
        if (estimatedTax == null || estimatedTax.signum() < 0) throw new IllegalArgumentException("Estimated tax is required");
        LocalDate start = LocalDate.of(fyStart, 4, 1), end = LocalDate.of(fyStart + 1, 3, 31);
        BigDecimal credit = BigDecimal.ZERO;
        for (TdsTransaction t : tds.findByTypeAndTransactionDateBetweenOrderByTransactionDateDesc("TDS", start, end))
            if ("RECEIVABLE".equalsIgnoreCase(t.getDirection())) credit = credit.add(t.getTaxAmount());
        BigDecimal net = estimatedTax.subtract(credit).max(BigDecimal.ZERO);
        boolean applicable = net.compareTo(MIN_LIABILITY) >= 0;
        List<IncomeTaxPayment> adv = payments.findByFyStartOrderByPaymentDateAsc(fyStart).stream()
                .filter(p -> "ADVANCE".equals(p.getPaymentType())).toList();
        int[] duePct = presumptive ? new int[]{100} : new int[]{15, 45, 75, 100};
        int[] interestPct = presumptive ? new int[]{100} : new int[]{12, 36, 75, 100};
        LocalDate[] due = presumptive ? new LocalDate[]{LocalDate.of(fyStart + 1, 3, 15)}
                : new LocalDate[]{LocalDate.of(fyStart, 6, 15), LocalDate.of(fyStart, 9, 15), LocalDate.of(fyStart, 12, 15), LocalDate.of(fyStart + 1, 3, 15)};
        List<Installment> rows = new ArrayList<>();
        for (int i = 0; i < due.length; i++) {
            final LocalDate d = due[i];
            BigDecimal paidCum = adv.stream().filter(p -> !p.getPaymentDate().isAfter(d)).map(IncomeTaxPayment::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal required = net.multiply(BigDecimal.valueOf(duePct[i])).divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP);
            BigDecimal intBase = net.multiply(BigDecimal.valueOf(interestPct[i])).divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP);
            BigDecimal shortfall = applicable ? required.subtract(paidCum).max(BigDecimal.ZERO) : BigDecimal.ZERO;
            int months = i == due.length - 1 ? 1 : 3;
            BigDecimal interest = applicable ? intBase.subtract(paidCum).max(BigDecimal.ZERO)
                    .multiply(new BigDecimal("0.01")).multiply(BigDecimal.valueOf(months)).setScale(2, java.math.RoundingMode.HALF_UP) : BigDecimal.ZERO;
            rows.add(new Installment(d, duePct[i], required, paidCum, shortfall, interest));
        }
        BigDecimal advPaid = adv.stream().map(IncomeTaxPayment::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Schedule(fyStart, estimatedTax, credit, net, applicable, rows, advPaid, net.subtract(advPaid).max(BigDecimal.ZERO), List.of(
                "TDS credit = TDS-receivable rows in books; TCS credits received by you are not modelled.",
                "Advance tax applies when net liability is 10,000 or more; the estimated interest is a simple 1% per month workpaper figure, not a notice amount.",
                "Presumptive taxpayers pay 100% by 15 March."));
    }

    @Transactional
    public IncomeTaxPayment record(IncomeTaxPayment in) {
        if (in == null || in.getAmount() == null || in.getAmount().signum() <= 0 || in.getPaymentDate() == null
                || !Set.of("ADVANCE", "SELF_ASSESSMENT", "REGULAR_ASSESSMENT").contains(String.valueOf(in.getPaymentType()))
                || in.getBsrCode() == null || !in.getBsrCode().matches("\\d{7}")
                || in.getChallanSerial() == null || in.getChallanSerial().isBlank())
            throw new IllegalArgumentException("Valid type, positive amount, payment date, 7-digit BSR code and challan serial are required");
        if (in.getPaymentDate().isAfter(LocalDate.now())) throw new IllegalArgumentException("Payment date cannot be in the future");
        IncomeTaxPayment p = new IncomeTaxPayment();
        p.setFyStart(in.getFyStart()); p.setPaymentType(in.getPaymentType()); p.setPaymentDate(in.getPaymentDate());
        p.setAmount(in.getAmount()); p.setBsrCode(in.getBsrCode()); p.setChallanSerial(in.getChallanSerial().trim());
        return payments.save(p);
    }
    public List<IncomeTaxPayment> list(int fyStart) { return payments.findByFyStartOrderByPaymentDateAsc(fyStart); }
}