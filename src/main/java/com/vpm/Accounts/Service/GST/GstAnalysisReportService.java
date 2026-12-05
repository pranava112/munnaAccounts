package com.vpm.Accounts.Service.GST;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vpm.Accounts.DTO.GST.ReportDtos.TaxAmounts;
import com.vpm.Accounts.Entity.GST.*;
import com.vpm.Accounts.Repository.GST.TdsTransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

import static com.vpm.Accounts.Service.GST.GSTReportDataService.*;

/**
 * NEW reports: ITC by supplier (GSTR-2B), RCM register, GST liability register,
 * GSTR-1 vs books, GSTR-3B vs books, and the compliance dashboard.
 */
@Service
@Transactional(readOnly = true)
public class GstAnalysisReportService {
    private static final BigDecimal TOLERANCE = new BigDecimal("1.00");

    private final GSTReportDataService data;
    private final GSTComplianceService compliance;
    private final Gstr1DetailedService gstr1;
    private final TdsTransactionRepository tds;
    private final ObjectMapper om;

    public GstAnalysisReportService(GSTReportDataService data, GSTComplianceService compliance,
            Gstr1DetailedService gstr1, TdsTransactionRepository tds, ObjectMapper om) {
        this.data = data; this.compliance = compliance; this.gstr1 = gstr1; this.tds = tds; this.om = om;
    }

    public record Comparison(String item, BigDecimal left, BigDecimal right, BigDecimal difference, String status) {}

    private Comparison cmp(String item, BigDecimal left, BigDecimal right) {
        BigDecimal l = n(left), r = n(right), d = l.subtract(r);
        return new Comparison(item, l, r, d, d.abs().compareTo(TOLERANCE) <= 0 ? "MATCHED" : "MISMATCH");
    }

    // ============ 1. ITC by supplier GSTIN (GSTR-2B vs purchase books) ============
    public record SupplierItc(String supplierGstin, int documents, int matched, int missingIn2B, int amountMismatch,
            int otherIssues, int pendingReview, TaxAmounts booksTax, TaxAmounts eligibleApproved) {}
    public record Itc2bReport(String period, List<SupplierItc> suppliers, List<GSTStatementLine> inStatementNotInBooks,
            TaxAmounts booksTotal, TaxAmounts statementTotal, TaxAmounts eligibleApprovedTotal, List<String> warnings) {}

    public Itc2bReport itcBySupplier(String period, Long registrationId) {
        GSTRegistration r = data.registration(registrationId);
        YearMonth ym = YearMonth.parse(period);
        List<GSTComplianceService.Match> matches = compliance.matching(period, r.getId());
        Map<String, List<GSTComplianceService.Match>> groups = new TreeMap<>();
        for (var m : matches)
            groups.computeIfAbsent(m.supplierGstin() == null || m.supplierGstin().isBlank() ? "UNREGISTERED" : m.supplierGstin(),
                    k -> new ArrayList<>()).add(m);
        List<SupplierItc> rows = new ArrayList<>();
        TaxAmounts booksTotal = zero(), eligibleTotal = zero();
        for (var e : groups.entrySet()) {
            TaxAmounts books = zero(), eligible = zero();
            int matched = 0, missing = 0, mismatch = 0, other = 0, pending = 0;
            for (var m : e.getValue()) {
                books = add(books, m.books());
                switch (m.matchStatus()) {
                    case "MATCHED" -> matched++;
                    case "MISSING_IN_2B" -> missing++;
                    case "AMOUNT_MISMATCH" -> mismatch++;
                    default -> other++;
                }
                if ("ELIGIBLE".equals(m.decision())) eligible = add(eligible, m.books());
                if ("PENDING".equals(m.decision()) || "STALE".equals(m.decision())) pending++;
            }
            rows.add(new SupplierItc(e.getKey(), e.getValue().size(), matched, missing, mismatch, other, pending, books, eligible));
            booksTotal = add(booksTotal, books); eligibleTotal = add(eligibleTotal, eligible);
        }
        var purchases = data.invoices(ym.atDay(1), ym.atEndOfMonth(), r.getId()).stream()
                .filter(i -> "PURCHASE".equals(i.getTransactionType())).toList();
        var statements = compliance.statementLines(period, r.getId());
        var notInBooks = statements.stream().filter(s -> "INVOICE".equals(s.getDocumentType()) && purchases.stream().noneMatch(i ->
                eq(s.getSupplierGstin(), i.getSupplierGSTIN())
                        && eq(s.getInvoiceNumber(), i.getSupplierDocumentNumber() == null ? i.getInvoiceNumber() : i.getSupplierDocumentNumber())
                        && s.getInvoiceDate().equals(i.getInvoiceDate()))).toList();
        TaxAmounts stmtTotal = zero();
        for (var s : statements) stmtTotal = add(stmtTotal, new TaxAmounts(n(s.getTaxableAmount()), n(s.getCgst()), n(s.getSgst()), n(s.getIgst()), n(s.getCess())));
        List<String> w = new ArrayList<>();
        if (statements.isEmpty()) w.add("No GSTR-2B lines imported for " + period + "; every purchase shows MISSING_IN_2B.");
        w.add("ITC is shown as approved only after an explicit ELIGIBLE decision with an exact 2B match.");
        return new Itc2bReport(period, rows, notInBooks, booksTotal, stmtTotal, eligibleTotal, w);
    }
    private boolean eq(String a, String b) { return a != null && b != null && a.trim().equalsIgnoreCase(b.trim()); }

    // ============ 2. RCM register ============
    public record RcmRow(String supplierGstin, String supplierName, String supplierType, String documentNo, LocalDate date,
            boolean adjustmentNote, String hsnSac, BigDecimal rate, TaxAmounts amounts) {}
    public record RcmReport(LocalDate from, LocalDate to, List<RcmRow> rows, TaxAmounts total, List<String> warnings) {}

    public RcmReport rcmRegister(LocalDate from, LocalDate to, Long registrationId) {
        List<RcmRow> rows = new ArrayList<>();
        TaxAmounts total = zero();
        for (var e : data.entries(from, to, registrationId)) {
            if (!"PURCHASE".equals(e.direction()) || !e.reverseCharge()) continue;
            boolean reg = e.partyGstin() != null && !e.partyGstin().isBlank();
            rows.add(new RcmRow(e.partyGstin(), e.partyName(), reg ? "Registered" : "Unregistered", e.number(), e.date(),
                    e.adjustment(), e.code(), e.rate(), e.amounts()));
            total = add(total, e.amounts());
        }
        rows.sort(Comparator.comparing(RcmRow::date).thenComparing(RcmRow::documentNo));
        return new RcmReport(from, to, rows, total, List.of(
                "RCM tax is payable in cash through the cash ledger; ITC on it is available only after payment.",
                "Supplier-type (registered/unregistered, notified services, s.9(4)) is derived from GSTIN presence only."));
    }

    // ============ 3. GST tax liability register (financial year) ============
    public record LiabilityRow(String period, TaxAmounts outward, TaxAmounts rcm, TaxAmounts netItc, BigDecimal cashRequired,
            BigDecimal paid, BigDecimal unpaid, String filingStatus, String arn, String error) {}
    public record LiabilityRegister(String financialYear, String gstin, List<LiabilityRow> rows, BigDecimal totalCashRequired,
            BigDecimal totalPaid, BigDecimal totalUnpaid, List<String> warnings) {}

    public LiabilityRegister liabilityRegister(int fyStart, Long registrationId) {
        if (fyStart < 2017 || fyStart > 9998) throw new IllegalArgumentException("Invalid financial year");
        GSTRegistration r = data.registration(registrationId);
        Map<String, String> filed = new HashMap<>();
        compliance.filingList().stream().filter(f -> r.getGstin().equals(f.getGstin()) && "GSTR3B".equals(f.getReturnType()))
                .forEach(f -> filed.put(f.getPeriod(), f.getArn()));
        List<LiabilityRow> rows = new ArrayList<>();
        BigDecimal tc = BigDecimal.ZERO, tp = BigDecimal.ZERO, tu = BigDecimal.ZERO;
        for (int i = 0; i < 12; i++) {
            YearMonth m = YearMonth.of(fyStart, 4).plusMonths(i);
            try {
                JsonNode t = om.valueToTree(compliance.preparation(m.toString(), r.getId()));
                TaxAmounts out = add(ta(t.path("section31").path("outwardTaxable")), ta(t.path("section31").path("zeroRated")));
                TaxAmounts rcm = ta(t.path("section31").path("inwardReverseCharge"));
                TaxAmounts net = ta(t.path("section4").path("netItc"));
                JsonNode c = t.path("utilization").path("cashRequired");
                BigDecimal cash = dec(c.path("igst")).add(dec(c.path("cgst"))).add(dec(c.path("sgst"))).add(dec(c.path("cess")));
                BigDecimal paid = BigDecimal.ZERO;
                for (var p : compliance.paymentList(m.toString(), r.getId()))
                    paid = paid.add(n(p.getIgst())).add(n(p.getCgst())).add(n(p.getSgst())).add(n(p.getCess()));
                BigDecimal unpaid = cash.subtract(paid).max(BigDecimal.ZERO);
                rows.add(new LiabilityRow(m.toString(), out, rcm, net, cash, paid, unpaid,
                        filed.containsKey(m.toString()) ? "FILED_EXTERNALLY" : "NOT_FILED", filed.get(m.toString()), null));
                tc = tc.add(cash); tp = tp.add(paid); tu = tu.add(unpaid);
            } catch (RuntimeException ex) {
                rows.add(new LiabilityRow(m.toString(), zero(), zero(), zero(), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                        "ERROR", null, ex.getMessage()));
            }
        }
        return new LiabilityRegister(fyStart + "-" + (fyStart + 1), r.getGstin(), rows, tc, tp, tu, List.of(
                "Cash required = this period's liability after applying approved ITC only; opening cash/credit ledger balances and interest/late fee are not included.",
                "Unpaid = cash required minus recorded payment evidence; compare with the portal's electronic ledgers."));
    }

    // ============ 4. GSTR-1 vs sales books ============
    public List<Comparison> gstr1VsBooks(LocalDate from, LocalDate to, Long registrationId) {
        var rep = gstr1.build(from, to, registrationId);
        TaxAmounts books = zero();
        BigDecimal nonTaxable = BigDecimal.ZERO;
        for (var e : data.entries(from, to, registrationId)) {
            if (!"SALES".equals(e.direction())) continue;
            if ("TAXABLE".equals(e.supplyType()) || "ZERO_RATED".equals(e.supplyType())) books = add(books, e.amounts());
            else nonTaxable = nonTaxable.add(e.amounts().taxable());
        }
        BigDecimal g1NonTaxable = BigDecimal.ZERO;
        for (var nr : rep.nilExemptNonGst()) g1NonTaxable = g1NonTaxable.add(nr.nilRated()).add(nr.exempted()).add(nr.nonGst());
        TaxAmounts g = rep.totalOutward();
        return List.of(
                cmp("Taxable value (Tables 4-7, 9)", g.taxable(), books.taxable()),
                cmp("Central tax", g.cgst(), books.cgst()), cmp("State/UT tax", g.sgst(), books.sgst()),
                cmp("Integrated tax", g.igst(), books.igst()), cmp("Cess", g.cess(), books.cess()),
                cmp("Nil / exempt / non-GST (Table 8)", g1NonTaxable, nonTaxable));
    }

    // ============ 5. GSTR-3B (filed totals) vs books ============
    public List<Comparison> gstr3bVsBooks(String period, Long registrationId) {
        GSTRegistration r = data.registration(registrationId);
        var declared = compliance.declaredReturns(period, r.getId());
        if (declared.size() != 1)
            return List.of(new Comparison("Declared GSTR-3B totals (import them first)", null, null, null,
                    declared.isEmpty() ? "RETURN_NOT_IMPORTED" : "DUPLICATE_RETURN_TOTALS"));
        GSTReturn d = declared.get(0);
        JsonNode t = om.valueToTree(compliance.preparation(period, r.getId()));
        TaxAmounts out = add(ta(t.path("section31").path("outwardTaxable")), ta(t.path("section31").path("zeroRated")));
        TaxAmounts itc = ta(t.path("section4").path("netItc"));
        TaxAmounts rev = ta(t.path("section4").path("itcReversed"));
        TaxAmounts rcm = ta(t.path("section31").path("inwardReverseCharge"));
        JsonNode c = t.path("utilization").path("cashRequired");
        BigDecimal cash = dec(c.path("igst")).add(dec(c.path("cgst"))).add(dec(c.path("sgst"))).add(dec(c.path("cess")));
        BigDecimal paid = BigDecimal.ZERO;
        for (var p : compliance.paymentList(period, r.getId()))
            paid = paid.add(n(p.getIgst())).add(n(p.getCgst())).add(n(p.getSgst())).add(n(p.getCess()));
        return List.of(
                cmp("Outward taxable value (3.1a+b)", out.taxable(), d.getOutwardTaxable()),
                cmp("Output CGST", out.cgst(), d.getOutwardCGST()), cmp("Output SGST", out.sgst(), d.getOutwardSGST()),
                cmp("Output IGST", out.igst(), d.getOutwardIGST()), cmp("Output cess", out.cess(), d.getOutwardCess()),
                cmp("Net ITC CGST", itc.cgst(), d.getInputCGST()), cmp("Net ITC SGST", itc.sgst(), d.getInputSGST()),
                cmp("Net ITC IGST", itc.igst(), d.getInputIGST()), cmp("Net ITC cess", itc.cess(), d.getInputCess()),
                cmp("ITC reversal", rev.totalTax(), d.getItcReversal()),
                cmp("RCM liability", rcm.totalTax(), d.getReverseCharge()),
                cmp("Tax payable in cash", cash, d.getTaxPayable()),
                cmp("Tax paid (payment evidence)", paid, d.getTaxPaid()));
    }

    // ============ 6. Compliance dashboard ============
    @SuppressWarnings("unchecked")
    public Map<String, Object> dashboard(String period, Long registrationId) {
        GSTRegistration r = data.registration(registrationId);
        YearMonth ym = YearMonth.parse(period);
        Map<String, Object> prep = compliance.preparation(period, r.getId());
        List<GSTComplianceService.Match> matches = (List<GSTComplianceService.Match>) prep.get("matches");
        long pending = matches.stream().filter(x -> "PENDING".equals(x.decision()) || "STALE".equals(x.decision())).count();
        long unmatched = matches.stream().filter(x -> !"MATCHED".equals(x.matchStatus())).count();
        int statements = compliance.statementLines(period, r.getId()).size();
        Set<String> filedTypes = new HashSet<>();
        compliance.filingList().stream().filter(f -> r.getGstin().equals(f.getGstin()) && period.equals(f.getPeriod()))
                .forEach(f -> filedTypes.add(f.getReturnType()));
        JsonNode t = om.valueToTree(prep);
        JsonNode c = t.path("utilization").path("cashRequired");
        BigDecimal cash = dec(c.path("igst")).add(dec(c.path("cgst"))).add(dec(c.path("sgst"))).add(dec(c.path("cess")));
        BigDecimal paid = BigDecimal.ZERO;
        for (var p : compliance.paymentList(period, r.getId()))
            paid = paid.add(n(p.getIgst())).add(n(p.getCgst())).add(n(p.getSgst())).add(n(p.getCess()));
        TaxAmounts output = add(ta(t.path("section31").path("outwardTaxable")), ta(t.path("section31").path("zeroRated")));
        TaxAmounts netItc = ta(t.path("section4").path("netItc"));
        long sales = t.path("saleCount").asLong();
        int purchases = matches.size();

        Map<String, Object> gst = new LinkedHashMap<>();
        gst.put("period", period); gst.put("gstin", r.getGstin());
        gst.put("outputTax", output.totalTax()); gst.put("netEligibleItc", netItc.totalTax());
        gst.put("netCashPayable", cash); gst.put("paymentEvidence", paid);
        gst.put("unpaid", cash.subtract(paid).max(BigDecimal.ZERO));
        gst.put("gstr2bLinesImported", statements);
        gst.put("purchasesPendingItcReview", pending);
        gst.put("purchasesNotMatchedTo2B", unmatched);
        gst.put("gstr1Status", status(filedTypes.contains("GSTR1"), sales > 0, true, true));
        gst.put("gstr2bReconciliationStatus", purchases == 0 ? "NOT_APPLICABLE"
                : statements == 0 ? "PENDING_IMPORT" : (pending == 0 && unmatched == 0 ? "RECONCILED" : "IN_PROGRESS"));
        boolean reconciled = purchases == 0 || (statements > 0 && pending == 0 && unmatched == 0);
        gst.put("gstr3bStatus", status(filedTypes.contains("GSTR3B"), sales > 0 || purchases > 0, reconciled,
                cash.subtract(paid).signum() <= 0));
        gst.put("gstr1DueDate", ym.plusMonths(1).atDay(11).toString());
        gst.put("gstr3bDueDate", ym.plusMonths(1).atDay(20).toString());

        int fy = ym.getMonthValue() >= 4 ? ym.getYear() : ym.getYear() - 1;
        BigDecimal payableOutstanding = BigDecimal.ZERO, receivableCredit = BigDecimal.ZERO;
        for (var x : tds.findByTypeAndTransactionDateBetweenOrderByTransactionDateDesc("TDS", LocalDate.of(fy, 4, 1), LocalDate.of(fy + 1, 3, 31))) {
            if ("PAYABLE".equalsIgnoreCase(x.getDirection())) payableOutstanding = payableOutstanding.add(n(x.getTaxAmount()).subtract(n(x.getTaxDeposited())).max(BigDecimal.ZERO));
            if ("RECEIVABLE".equalsIgnoreCase(x.getDirection())) receivableCredit = receivableCredit.add(n(x.getTaxAmount()));
        }
        Map<String, Object> tdsBox = new LinkedHashMap<>();
        tdsBox.put("financialYear", fy + "-" + (fy + 1));
        tdsBox.put("tdsPayableOutstanding", payableOutstanding);
        tdsBox.put("tdsReceivableCredit", receivableCredit);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("gst", gst); out.put("tds", tdsBox);
        out.put("warnings", List.of("Due dates are the standard monthly-filer dates (11th / 20th); QRMP, state-wise extensions and notified relaxations are not modelled.",
                "Statuses follow: CALCULATED -> RECONCILED -> READY_FOR_FILING -> ACKNOWLEDGED (ARN recorded). No portal filing is performed by this system."));
        return out;
    }
    private String status(boolean filed, boolean hasData, boolean reconciled, boolean paid) {
        if (filed) return "ACKNOWLEDGED";
        if (!hasData) return "NOT_STARTED";
        if (reconciled && paid) return "READY_FOR_FILING";
        return reconciled ? "RECONCILED" : "CALCULATED";
    }

    private TaxAmounts ta(JsonNode n) {
        return new TaxAmounts(dec(n.path("taxableValue")), dec(n.path("cgst")), dec(n.path("sgst")), dec(n.path("igst")), dec(n.path("cess")));
    }
    private BigDecimal dec(JsonNode n) { return n == null || n.isMissingNode() || n.isNull() ? BigDecimal.ZERO : n.decimalValue(); }
}