package com.vpm.Accounts.Service.GST;

import com.vpm.Accounts.Entity.GST.TaxSlab;
import com.vpm.Accounts.Repository.GST.TaxSlabRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * NEW: business-income computation (books -> taxable income -> tax), block depreciation workpaper,
 * ITR form selector and a preliminary tax-audit indicator.
 * Implement ProfitLossProvider with your existing Profit & Loss service to pull book profit automatically.
 */
@Service
@Transactional(readOnly = true)
public class IncomeTaxService {
    public interface ProfitLossProvider { BigDecimal netProfit(LocalDate from, LocalDate to); }

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private final TaxSlabRepository slabs;
    private final ObjectProvider<ProfitLossProvider> profitProvider;

    public IncomeTaxService(TaxSlabRepository slabs, ObjectProvider<ProfitLossProvider> profitProvider) {
        this.slabs = slabs; this.profitProvider = profitProvider;
    }

    // ---------------- computation ----------------
    public record Adjustment(String label, BigDecimal amount) {}
    public record Step(String label, BigDecimal amount) {}
    public record ComputationRequest(String taxYear, String entityType, String regime, BigDecimal accountingNetProfit,
            LocalDate from, LocalDate to, List<Adjustment> addBacks, List<Adjustment> deductions,
            BigDecimal bookDepreciation, BigDecimal taxDepreciation, BigDecimal otherIncome, BigDecimal chapterVIADeductions,
            BigDecimal surcharge, BigDecimal rebate, BigDecimal cessPercent,
            BigDecimal tdsTcsCredit, BigDecimal advanceTaxPaid, BigDecimal selfAssessmentPaid) {}
    public record Computation(List<Step> steps, BigDecimal businessIncome, BigDecimal totalIncome, BigDecimal taxOnIncome,
            BigDecimal surcharge, BigDecimal rebate, BigDecimal cess, BigDecimal totalTax, BigDecimal credits,
            BigDecimal netPayableOrRefund, List<String> warnings) {}

    public Computation compute(ComputationRequest r) {
        if (r == null || r.taxYear() == null || r.entityType() == null) throw new IllegalArgumentException("taxYear and entityType are required");
        BigDecimal profit = r.accountingNetProfit();
        if (profit == null) {
            ProfitLossProvider p = profitProvider.getIfAvailable();
            if (p == null || r.from() == null || r.to() == null)
                throw new IllegalArgumentException("Provide accountingNetProfit, or register a ProfitLossProvider bean and pass from/to");
            profit = p.netProfit(r.from(), r.to());
        }
        List<Step> steps = new ArrayList<>();
        steps.add(new Step("Net profit per books", profit));
        BigDecimal add = sum(r.addBacks()).add(nz(r.bookDepreciation()));
        BigDecimal less = sum(r.deductions()).add(nz(r.taxDepreciation()));
        steps.add(new Step("Add: disallowed items + book depreciation", add));
        steps.add(new Step("Less: allowed items + tax depreciation", less));
        BigDecimal business = profit.add(add).subtract(less);
        steps.add(new Step("Income from business / profession", business));
        BigDecimal gross = business.add(nz(r.otherIncome()));
        steps.add(new Step("Gross total income (incl. other income)", gross));
        BigDecimal total = gross.subtract(nz(r.chapterVIADeductions())).max(BigDecimal.ZERO);
        total = total.divide(BigDecimal.TEN, 0, RoundingMode.HALF_UP).multiply(BigDecimal.TEN);   // rounded to nearest 10
        steps.add(new Step("Total income (rounded to nearest 10)", total));
        BigDecimal tax = slabTax(r.taxYear(), r.entityType(), r.regime(), total);
        BigDecimal surcharge = nz(r.surcharge()), rebate = nz(r.rebate());
        BigDecimal afterRebate = tax.add(surcharge).subtract(rebate).max(BigDecimal.ZERO);
        BigDecimal cessPct = r.cessPercent() == null ? BigDecimal.valueOf(4) : r.cessPercent();
        BigDecimal cess = afterRebate.multiply(cessPct).divide(HUNDRED, 2, RoundingMode.HALF_UP);
        BigDecimal totalTax = afterRebate.add(cess).setScale(0, RoundingMode.HALF_UP);   // payable rounded to nearest rupee
        BigDecimal credits = nz(r.tdsTcsCredit()).add(nz(r.advanceTaxPaid())).add(nz(r.selfAssessmentPaid()));
        steps.add(new Step("Tax on total income (slabs)", tax));
        steps.add(new Step("Total tax liability", totalTax));
        steps.add(new Step("Less: TDS/TCS + advance + self-assessment", credits));
        List<String> w = new ArrayList<>(List.of(
                "Surcharge and rebate are taken from your input; they are not derived here.",
                "Loss set-off / carry-forward, MAT/AMT, capital-gains special rates and interest/fee for late filing are not computed.",
                "Slabs come from the income_tax_slabs table; verify them against the Finance Act for the tax year."));
        if (business.signum() < 0) w.add("Business loss: total income is floored at zero; carry-forward is not tracked.");
        return new Computation(steps, business, total, tax, surcharge, rebate, cess, totalTax, credits, totalTax.subtract(credits), w);
    }

    private BigDecimal slabTax(String taxYear, String entityType, String regime, BigDecimal income) {
        List<TaxSlab> rows = slabs.findByTaxYearAndEntityTypeAndRegimeOrderByLowerLimitAsc(taxYear, entityType.toUpperCase(), regime == null ? "NA" : regime.toUpperCase());
        if (rows.isEmpty()) throw new IllegalArgumentException("No slabs loaded for " + taxYear + "/" + entityType + "/" + regime + " in income_tax_slabs");
        BigDecimal tax = BigDecimal.ZERO;
        for (TaxSlab s : rows) {
            BigDecimal upper = s.getUpperLimit() == null ? income : income.min(s.getUpperLimit());
            BigDecimal part = upper.subtract(s.getLowerLimit());
            if (part.signum() > 0) tax = tax.add(part.multiply(s.getRatePercent()).divide(HUNDRED, 2, RoundingMode.HALF_UP));
        }
        return tax;
    }
    private BigDecimal sum(List<Adjustment> l) { return l == null ? BigDecimal.ZERO : l.stream().map(a -> nz(a.amount())).reduce(BigDecimal.ZERO, BigDecimal::add); }
    private BigDecimal nz(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }

    // ---------------- depreciation (block-wise WDV workpaper) ----------------
    public record BlockInput(String block, BigDecimal ratePercent, BigDecimal openingWdv, BigDecimal additionsFullYear,
            BigDecimal additionsHalfYear, BigDecimal saleProceeds) {}
    public record BlockResult(String block, BigDecimal ratePercent, BigDecimal openingWdv, BigDecimal additions, BigDecimal sales,
            BigDecimal depreciation, BigDecimal closingWdv, BigDecimal capitalGainOnBlockCeasing, String note) {}
    public record DepreciationReport(List<BlockResult> blocks, BigDecimal totalDepreciation, List<String> warnings) {}

    public DepreciationReport depreciation(List<BlockInput> in) {
        if (in == null || in.isEmpty()) throw new IllegalArgumentException("At least one asset block is required");
        List<BlockResult> out = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (BlockInput b : in) {
            BigDecimal rate = nz(b.ratePercent());
            if (rate.signum() < 0 || rate.compareTo(HUNDRED) > 0) throw new IllegalArgumentException("Invalid depreciation rate for " + b.block());
            BigDecimal open = nz(b.openingWdv()), full = nz(b.additionsFullYear()), half = nz(b.additionsHalfYear()), sale = nz(b.saleProceeds());
            BigDecimal pool = open.add(full).add(half).subtract(sale);
            if (pool.signum() <= 0) {
                out.add(new BlockResult(b.block(), rate, open, full.add(half), sale, BigDecimal.ZERO, BigDecimal.ZERO, pool.negate(),
                        "Sale proceeds exceed block value: review capital gains on block"));
                continue;
            }
            BigDecimal fullBase = open.add(full).subtract(sale), halfBase = half;
            if (fullBase.signum() < 0) { halfBase = half.add(fullBase).max(BigDecimal.ZERO); fullBase = BigDecimal.ZERO; }
            BigDecimal dep = fullBase.multiply(rate).add(halfBase.multiply(rate).divide(BigDecimal.valueOf(2), 6, RoundingMode.HALF_UP))
                    .divide(HUNDRED, 2, RoundingMode.HALF_UP);
            out.add(new BlockResult(b.block(), rate, open, full.add(half), sale, dep, pool.subtract(dep), BigDecimal.ZERO, ""));
            total = total.add(dep);
        }
        return new DepreciationReport(out, total, List.of(
                "Half-year rule applies to additions put to use for less than 180 days; additional depreciation, caps and special blocks are not modelled.",
                "Rates must come from the applicable Rules/Schedule for the tax year."));
    }

    // ---------------- ITR form selector ----------------
    public record FormInfo(String form, String lawVersion, String note) {}

    public FormInfo itrForm(String entityType, boolean presumptive, String lawVersion) {
        String law = lawVersion == null ? "ITA_1961" : lawVersion.toUpperCase();
        if (!"ITA_1961".equals(law))
            return new FormInfo("TO_BE_CONFIGURED", law, "Tax Year 2026-27 onwards: use the forms prescribed under the Income-tax Act, 2025 and store them with version/effective date.");
        String e = entityType == null ? "" : entityType.toUpperCase();
        return switch (e) {
            case "INDIVIDUAL", "HUF" -> presumptive
                    ? new FormInfo("ITR-4", law, "Only if every ITR-4 eligibility condition is met; otherwise ITR-3.")
                    : new FormInfo("ITR-3", law, "Individual/HUF with business or professional income.");
            case "FIRM", "PARTNERSHIP", "LLP" -> new FormInfo("ITR-5", law, "");
            case "COMPANY" -> new FormInfo("ITR-6", law, "Companies claiming exemption under section 11 file ITR-7 instead.");
            case "TRUST", "NGO" -> new FormInfo("ITR-7", law, "Eligible charitable/religious trusts and institutions.");
            default -> throw new IllegalArgumentException("Unknown entity type: " + entityType);
        };
    }

    // ---------------- preliminary tax-audit indicator ----------------
    public record AuditIndicator(boolean likelyApplicable, List<String> reasons, List<String> warnings) {}

    public AuditIndicator taxAuditIndicator(BigDecimal turnover, boolean profession, BigDecimal cashReceiptPercent,
            BigDecimal cashPaymentPercent, boolean presumptiveOptOutWithLowProfit, String lawVersion) {
        BigDecimal t = nz(turnover);
        List<String> reasons = new ArrayList<>();
        if (profession) {
            if (t.compareTo(new BigDecimal("5000000")) > 0) reasons.add("Gross receipts exceed 50 lakh (profession).");
        } else {
            boolean low = nz(cashReceiptPercent).compareTo(BigDecimal.valueOf(5)) <= 0 && nz(cashPaymentPercent).compareTo(BigDecimal.valueOf(5)) <= 0;
            BigDecimal limit = low ? new BigDecimal("100000000") : new BigDecimal("10000000");
            if (t.compareTo(limit) > 0) reasons.add("Turnover exceeds " + (low ? "10 crore (cash receipts and payments each <= 5%)" : "1 crore") + ".");
        }
        if (presumptiveOptOutWithLowProfit) reasons.add("Presumptive scheme opted out with profit below deemed rate: audit conditions may apply.");
        List<String> w = new ArrayList<>(List.of("Preliminary indicator only; actual applicability depends on statutory conditions and a CA's review."));
        if (lawVersion != null && !"ITA_1961".equalsIgnoreCase(lawVersion))
            w.add("Thresholds above follow the 1961 Act. For Tax Year 2026-27 verify against the Income-tax Act, 2025 and Form 26.");
        return new AuditIndicator(!reasons.isEmpty(), reasons, w);
    }
}