package com.vpm.Accounts.Service.GST;

import com.vpm.Accounts.Entity.GST.TdsRule;
import com.vpm.Accounts.Entity.GST.TdsTransaction;
import com.vpm.Accounts.Repository.GST.TdsRuleRepository;
import com.vpm.Accounts.Repository.GST.TdsTransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** NEW: threshold-aware TDS suggestion (rate from tds_rules, cumulative per party per FY). */
@Service
@Transactional(readOnly = true)
public class TdsEngineService {
    private static final BigDecimal TWENTY = new BigDecimal("20");
    private final TdsRuleRepository rules;
    private final TdsTransactionRepository txns;

    public TdsEngineService(TdsRuleRepository rules, TdsTransactionRepository txns) { this.rules = rules; this.txns = txns; }

    public record Suggestion(String section, String lawVersion, BigDecimal rateApplied, String rateBasis, BigDecimal taxableBase,
            BigDecimal tax, boolean deductible, BigDecimal cumulativeBefore, BigDecimal cumulativeAfter, List<String> notes) {}

    public Suggestion suggest(String section, String partyName, String partyPan, String partyCategory, BigDecimal amount, LocalDate date) {
        if (section == null || section.isBlank() || amount == null || amount.signum() < 0 || date == null)
            throw new IllegalArgumentException("Section, amount and date are required");
        String sec = section.trim().toUpperCase();
        TdsRule rule = rules.findBySectionAndActiveTrue(sec).stream()
                .filter(r -> !date.isBefore(r.getEffectiveFrom()) && (r.getEffectiveTo() == null || !date.isAfter(r.getEffectiveTo())))
                .filter(r -> r.getPayeeType() == null || r.getPayeeType().equalsIgnoreCase(partyCategory))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("No active TDS rule for section " + sec + " on " + date + ". Load it in tds_rules."));
        int fy = date.getMonthValue() >= 4 ? date.getYear() : date.getYear() - 1;
        boolean hasPan = partyPan != null && !partyPan.isBlank();
        BigDecimal before = BigDecimal.ZERO, taxedBase = BigDecimal.ZERO;
        for (TdsTransaction t : txns.findByTypeAndTransactionDateBetweenOrderByTransactionDateDesc("TDS", LocalDate.of(fy, 4, 1), LocalDate.of(fy + 1, 3, 31))) {
            if (!"PAYABLE".equalsIgnoreCase(t.getDirection()) || !sec.equalsIgnoreCase(t.getSection()) || t.getTransactionDate().isAfter(date)) continue;
            boolean same = hasPan ? partyPan.trim().equalsIgnoreCase(t.getPartyPan()) : partyName != null && partyName.trim().equalsIgnoreCase(t.getPartyName());
            if (!same) continue;
            before = before.add(t.getTaxableAmount());
            if (t.getTaxAmount().signum() > 0) taxedBase = taxedBase.add(t.getTaxableAmount());
        }
        BigDecimal after = before.add(amount), single = nz(rule.getSingleThreshold()), annual = nz(rule.getAnnualThreshold());
        List<String> notes = new ArrayList<>();
        BigDecimal base = BigDecimal.ZERO;
        boolean deductible = false;
        if (single.signum() == 0 && annual.signum() == 0) { deductible = true; base = amount; }
        else if (annual.signum() > 0 && after.compareTo(annual) > 0) { deductible = true; base = after.subtract(taxedBase); }
        else if (single.signum() > 0 && amount.compareTo(single) > 0) { deductible = true; base = amount; }
        if (!deductible) notes.add("Below single/annual threshold; no TDS yet.");
        else notes.add("Assumes TDS applies on the whole amount once a threshold is crossed (true for most sections; verify the section).");
        BigDecimal rate = rule.getRate(); String basis = "Rule rate (" + rule.getLawVersion() + ")";
        if (!hasPan) {
            rate = rule.getRateNoPan() != null ? rule.getRateNoPan() : rule.getRate().multiply(BigDecimal.valueOf(2)).max(TWENTY);
            basis = "Higher rate: PAN not available";
            notes.add("PAN missing: higher rate applied. Collect PAN to avoid it.");
        }
        BigDecimal tax = base.multiply(rate).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        notes.add("Suggestion only. Verify thresholds, lower-deduction certificates (Form 13/15G/15H) and the current rate table.");
        return new Suggestion(rule.getSection(), rule.getLawVersion(), rate, basis, base, tax, deductible, before, after, notes);
    }
    private BigDecimal nz(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }
}