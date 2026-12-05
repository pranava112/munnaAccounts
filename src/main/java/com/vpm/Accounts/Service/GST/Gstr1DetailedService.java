package com.vpm.Accounts.Service.GST;

import com.vpm.Accounts.DTO.GST.ReportDtos.TaxAmounts;
import com.vpm.Accounts.Entity.CreditDebitNote;
import com.vpm.Accounts.Entity.GST.*;
import com.vpm.Accounts.Enum.InvoiceStatus;
import com.vpm.Accounts.Enum.NoteType;
import com.vpm.Accounts.Repository.GST.CreditDebitNoteRepository;
import com.vpm.Accounts.Repository.GST.EInvoiceRecordRepository;
import com.vpm.Accounts.Repository.GST.TaxInvoiceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

import static com.vpm.Accounts.Service.GST.GSTReportDataService.*;

/**
 * NEW: Table-wise GSTR-1 working (4 B2B, 5 B2CL, 6 Exports, 7 B2CS, 8 Nil/Exempt/Non-GST,
 * 9 CDNR/CDNUR, 12 HSN split B2B/B2C with UQC, 13 document summary).
 * The older GSTR1SummaryDTO logic mixes nil/exempt/non-GST supplies into B2B/B2CS and has
 * no Table 8, CDNUR or UQC; this service replaces it for reporting.
 */
@Service
@Transactional(readOnly = true)
public class Gstr1DetailedService {
    public enum Cat { B2B, B2CL, B2CS, EXPORT }

    private static final BigDecimal LIMIT_OLD = new BigDecimal("250000");
    private static final BigDecimal LIMIT_NEW = new BigDecimal("100000");
    private static final LocalDate LIMIT_CHANGE = LocalDate.of(2024, 8, 1);

    public record RateAmt(BigDecimal rate, TaxAmounts amounts) {}
    public record InvoiceRow(String ctin, String customerName, String invoiceNo, LocalDate invoiceDate,
            BigDecimal invoiceValue, String placeOfSupply, String reverseCharge, String irn, List<RateAmt> items) {}
    public record ExportRow(String exportType, String invoiceNo, LocalDate invoiceDate,
            BigDecimal invoiceValue, List<RateAmt> items) {}
    public record NoteRow(String ctin, String customerName, String noteType, String noteNo, LocalDate noteDate,
            String originalInvoiceNo, LocalDate originalInvoiceDate, String placeOfSupply, BigDecimal noteValue,
            String reason, String urType, List<RateAmt> items) {}
    public record B2csRow(String placeOfSupply, String supplyType, BigDecimal rate, TaxAmounts amounts) {}
    public record NilRow(String supplyCode, String description, BigDecimal nilRated, BigDecimal exempted, BigDecimal nonGst) {}
    public record HsnRow(String code, String description, String uqc, BigDecimal rate, BigDecimal quantity,
            BigDecimal totalValue, TaxAmounts amounts) {}
    public record DocRow(String documentType, String fromNumber, String toNumber, int totalIssued, int cancelled) {}
    public record Report(String gstin, String legalName, LocalDate from, LocalDate to,
            List<InvoiceRow> b2b, List<InvoiceRow> b2cl, List<B2csRow> b2cs, List<ExportRow> exports,
            List<NoteRow> cdnr, List<NoteRow> cdnur, List<NilRow> nilExemptNonGst,
            List<HsnRow> hsnB2b, List<HsnRow> hsnB2c, List<DocRow> documents,
            TaxAmounts totalOutward, List<String> warnings) {}

    private record HKey(boolean b2b, String code, String uqc, BigDecimal rate) {}
    private record B2csKey(String pos, String type, BigDecimal rate) {}

    private static final class Acc {
        final Map<HKey, TaxAmounts> amt = new HashMap<>();
        final Map<HKey, BigDecimal> qty = new HashMap<>();
        final Map<HKey, String> desc = new HashMap<>();
        final Map<B2csKey, TaxAmounts> b2cs = new HashMap<>();
        final BigDecimal[][] nil = new BigDecimal[4][3];
        Acc() { for (BigDecimal[] r : nil) Arrays.fill(r, BigDecimal.ZERO); }
        void hsn(boolean b2b, String code, String uqc, BigDecimal rate, String d, BigDecimal q, TaxAmounts a) {
            HKey k = new HKey(b2b, code == null || code.isBlank() ? "UNCLASSIFIED" : code.trim(),
                    uqc == null ? "" : uqc, rate.stripTrailingZeros());
            amt.merge(k, a, GSTReportDataService::add);
            qty.merge(k, q, BigDecimal::add);
            if (d != null) desc.putIfAbsent(k, d);
        }
        void nil(int idx, String type, BigDecimal v) {
            int c = "NIL_RATED".equals(type) ? 0 : "EXEMPT".equals(type) ? 1 : 2;
            nil[idx][c] = nil[idx][c].add(v);
        }
    }

    private final GSTReportDataService data;
    private final TaxInvoiceRepository invoiceRepo;
    private final CreditDebitNoteRepository noteRepo;
    private final EInvoiceRecordRepository eInvoiceRepo;

    public Gstr1DetailedService(GSTReportDataService data, TaxInvoiceRepository invoiceRepo,
            CreditDebitNoteRepository noteRepo, EInvoiceRecordRepository eInvoiceRepo) {
        this.data = data; this.invoiceRepo = invoiceRepo; this.noteRepo = noteRepo; this.eInvoiceRepo = eInvoiceRepo;
    }

    public Report build(LocalDate from, LocalDate to, Long registrationId) {
        if (from == null || to == null || from.isAfter(to)) throw new IllegalArgumentException("Invalid date range");
        GSTRegistration reg = data.registration(registrationId);
        Acc acc = new Acc();
        Set<String> warnings = new LinkedHashSet<>();
        List<InvoiceRow> b2b = new ArrayList<>(), b2cl = new ArrayList<>();
        List<ExportRow> exports = new ArrayList<>();
        List<NoteRow> cdnr = new ArrayList<>(), cdnur = new ArrayList<>();
        Map<Long, TaxInvoice> cache = new HashMap<>();

        List<TaxInvoice> invoices = data.invoices(from, to, reg.getId()).stream()
                .filter(i -> "SALES".equalsIgnoreCase(i.getTransactionType())).toList();

        for (TaxInvoice inv : invoices) {
            Cat cat = classify(inv, reg);
            boolean registered = notBlank(inv.getCustomerGSTIN());
            boolean inter = isInter(inv, reg);
            if (inv.getLines() == null || inv.getLines().isEmpty()) {
                warnings.add("Invoice " + inv.getInvoiceNumber() + " has no lines; excluded from item tables.");
                continue;
            }
            Map<BigDecimal, TaxAmounts> byRate = new TreeMap<>();
            for (TaxInvoiceLine l : inv.getLines()) {
                String type = lineType(inv, l);
                TaxAmounts a = normalizedIntraStateTax(new TaxAmounts(n(l.getTaxableAmount()), n(l.getCgst()),
                        n(l.getSgst()), n(l.getIgst()), n(l.getCess())));
                if (blank(l.getHsnSacCode())) warnings.add("Invoice " + inv.getInvoiceNumber() + " line '" + l.getDescription() + "' has no HSN/SAC.");
                if (blank(l.getGstUqc()) && !isSac(l.getHsnSacCode()))
                    warnings.add("Invoice " + inv.getInvoiceNumber() + " line '" + l.getDescription() + "' has no UQC.");
                acc.hsn(registered, l.getHsnSacCode(), l.getGstUqc(), n(l.getGstRate()), l.getDescription(), n(l.getQuantity()), a);
                if (!"TAXABLE".equals(type) && !"ZERO_RATED".equals(type)) { acc.nil(nilIdx(inter, registered), type, a.taxable()); continue; }
                if ("ZERO_RATED".equals(type) && cat != Cat.EXPORT)
                    warnings.add("Zero-rated supply on " + inv.getInvoiceNumber() + ": SEZ / deemed-export type is not stored; review before filing.");
                byRate.merge(n(l.getGstRate()).setScale(2, RoundingMode.HALF_UP), a, GSTReportDataService::add);
            }
            if (byRate.isEmpty()) continue;
            List<RateAmt> items = byRate.entrySet().stream().map(e -> new RateAmt(e.getKey(), e.getValue())).toList();
            String pos = pos(inv);
            switch (cat) {
                case EXPORT -> exports.add(new ExportRow(items.stream().anyMatch(i -> i.amounts().igst().signum() > 0) ? "WPAY" : "WOPAY",
                        inv.getInvoiceNumber(), inv.getInvoiceDate(), n(inv.getGrandTotal()), items));
                case B2B -> {
                    String irn = null;
                    if (reg.isEInvoiceEnabled()) {
                        irn = eInvoiceRepo.findByInvoiceId(inv.getId()).map(EInvoiceRecord::getIrn).orElse(null);
                        if (blank(irn)) warnings.add("B2B invoice " + inv.getInvoiceNumber() + " has no IRN although e-invoicing is enabled.");
                    }
                    b2b.add(new InvoiceRow(inv.getCustomerGSTIN().trim().toUpperCase(), inv.getCustomerName(), inv.getInvoiceNumber(),
                            inv.getInvoiceDate(), n(inv.getGrandTotal()), pos, inv.isReverseCharge() ? "Y" : "N", irn, items));
                }
                case B2CL -> b2cl.add(new InvoiceRow(null, inv.getCustomerName(), inv.getInvoiceNumber(), inv.getInvoiceDate(),
                        n(inv.getGrandTotal()), pos, "N", null, items));
                case B2CS -> items.forEach(i -> acc.b2cs.merge(new B2csKey(pos, inter ? "INTER" : "INTRA", i.rate().stripTrailingZeros()),
                        i.amounts(), GSTReportDataService::add));
            }
        }

        // ---- credit / debit notes (reported by note date) ----
        List<CreditDebitNote> confirmed = notesOf(from, to, InvoiceStatus.CONFIRMED, reg, cache);
        for (CreditDebitNote note : confirmed) {
            TaxInvoice orig = orig(note.getOriginalInvoiceId(), cache);
            boolean credit = isCredit(note);
            BigDecimal sign = credit ? BigDecimal.ONE.negate() : BigDecimal.ONE;
            Cat cat = classify(orig, reg);
            boolean registered = notBlank(orig.getCustomerGSTIN());
            boolean inter = isInter(orig, reg);
            Map<Long, TaxInvoiceLine> originals = new HashMap<>();
            for (TaxInvoiceLine ol : orig.getLines()) originals.put(ol.getId(), ol);
            Map<BigDecimal, TaxAmounts> byRate = new TreeMap<>();
            for (CreditDebitNoteLine l : note.getLines()) {
                TaxInvoiceLine ol = originals.get(l.getOriginalInvoiceLineId());
                String type = ol == null ? "TAXABLE" : lineType(orig, ol);
                TaxAmounts a = normalizedIntraStateTax(new TaxAmounts(n(l.getTaxableAmount()), n(l.getCgst()),
                        n(l.getSgst()), n(l.getIgst()), n(l.getCess())));
                acc.hsn(registered, l.getHsnSacCode(), ol == null ? null : ol.getGstUqc(), n(l.getGstRate()),
                        l.getDescription(), n(l.getQuantity()).multiply(sign), scale(a, sign));
                if (!"TAXABLE".equals(type) && !"ZERO_RATED".equals(type)) { acc.nil(nilIdx(inter, registered), type, a.taxable().multiply(sign)); continue; }
                byRate.merge(n(l.getGstRate()).setScale(2, RoundingMode.HALF_UP), a, GSTReportDataService::add);
            }
            if (byRate.isEmpty()) continue;
            List<RateAmt> items = byRate.entrySet().stream().map(e -> new RateAmt(e.getKey(), e.getValue())).toList();
            String pos = pos(orig);
            if (cat == Cat.B2CS) {   // unregistered small supplies: netted into Table 7
                items.forEach(i -> acc.b2cs.merge(new B2csKey(pos, inter ? "INTER" : "INTRA", i.rate().stripTrailingZeros()),
                        scale(i.amounts(), sign), GSTReportDataService::add));
                continue;
            }
            String ur = cat == Cat.B2B ? null : cat == Cat.B2CL ? "B2CL"
                    : items.stream().anyMatch(i -> i.amounts().igst().signum() != 0) ? "EXPWP" : "EXPWOP";
            NoteRow row = new NoteRow(registered ? orig.getCustomerGSTIN().trim().toUpperCase() : null, orig.getCustomerName(),
                    credit ? "C" : "D", note.getNoteNumber(), note.getNoteDate(), orig.getInvoiceNumber(), orig.getInvoiceDate(),
                    pos, n(note.getTotal()), note.getReason(), ur, items);
            (cat == Cat.B2B ? cdnr : cdnur).add(row);
        }

        // ---- totals: Table 4 + 5 + 6 + 7 + 9 ----
        TaxAmounts total = zero();
        for (InvoiceRow r : b2b) total = add(total, sum(r.items(), BigDecimal.ONE));
        for (InvoiceRow r : b2cl) total = add(total, sum(r.items(), BigDecimal.ONE));
        for (ExportRow r : exports) total = add(total, sum(r.items(), BigDecimal.ONE));
        for (TaxAmounts a : acc.b2cs.values()) total = add(total, a);
        for (NoteRow r : cdnr) total = add(total, sum(r.items(), "C".equals(r.noteType()) ? BigDecimal.ONE.negate() : BigDecimal.ONE));
        for (NoteRow r : cdnur) total = add(total, sum(r.items(), "C".equals(r.noteType()) ? BigDecimal.ONE.negate() : BigDecimal.ONE));

        // ---- Table 13: documents issued ----
        List<String> invNos = new ArrayList<>(invoices.stream().map(TaxInvoice::getInvoiceNumber).toList());
        List<TaxInvoice> cancelledInv = invoiceRepo.findByInvoiceDateBetweenAndStatus(from, to, InvoiceStatus.CANCELLED).stream()
                .filter(i -> "SALES".equalsIgnoreCase(i.getTransactionType()) && reg.getGstin().equalsIgnoreCase(i.getSupplierGSTIN())).toList();
        cancelledInv.forEach(i -> invNos.add(i.getInvoiceNumber()));
        List<CreditDebitNote> cancelledNotes = notesOf(from, to, InvoiceStatus.CANCELLED, reg, cache);
        List<DocRow> docs = List.of(
                doc("Invoices for outward supply", invNos, cancelledInv.size()),
                doc("Credit notes", noteNos(confirmed, cancelledNotes, true), (int) cancelledNotes.stream().filter(this::isCredit).count()),
                doc("Debit notes", noteNos(confirmed, cancelledNotes, false), (int) cancelledNotes.stream().filter(x -> !isCredit(x)).count()));

        String[] codes = {"INTRAB2B", "INTRAB2C", "INTRB2B", "INTRB2C"};
        String[] labels = {"Intra-State supplies to registered persons", "Intra-State supplies to unregistered persons",
                "Inter-State supplies to registered persons", "Inter-State supplies to unregistered persons"};
        List<NilRow> nil = new ArrayList<>();
        for (int i = 0; i < 4; i++) nil.add(new NilRow(codes[i], labels[i], acc.nil[i][0], acc.nil[i][1], acc.nil[i][2]));

        List<B2csRow> b2cs = acc.b2cs.entrySet().stream()
                .map(e -> new B2csRow(e.getKey().pos(), e.getKey().type(), e.getKey().rate(), e.getValue()))
                .sorted(Comparator.comparing(B2csRow::placeOfSupply).thenComparing(B2csRow::rate)).toList();
        warnings.add("Working paper: amendments (Tables 9A/9C), advances (11) and SEZ/deemed-export types are not stored. Aggregate turnover must be entered on the portal.");
        return new Report(reg.getGstin(), reg.getLegalName(), from, to, b2b, b2cl, b2cs, exports, cdnr, cdnur, nil,
                hsnRows(acc, true), hsnRows(acc, false), docs, total, new ArrayList<>(warnings));
    }

    // ---------------- helpers ----------------
    public Cat classify(TaxInvoice i, GSTRegistration reg) {
        if ("96".equals(i.getPlaceOfSupply()) || "EXPORT".equalsIgnoreCase(i.getCustomerStateCode())) return Cat.EXPORT;
        if (notBlank(i.getCustomerGSTIN())) return Cat.B2B;
        BigDecimal limit = i.getInvoiceDate().isBefore(LIMIT_CHANGE) ? LIMIT_OLD : LIMIT_NEW;
        return isInter(i, reg) && n(i.getGrandTotal()).compareTo(limit) > 0 ? Cat.B2CL : Cat.B2CS;
    }
    private boolean isInter(TaxInvoice i, GSTRegistration reg) {
        String p = pos(i);
        return !p.isBlank() && !p.equals(reg.getStateCode());
    }
    private String pos(TaxInvoice i) {
        String p = notBlank(i.getPlaceOfSupply()) ? i.getPlaceOfSupply() : i.getCustomerStateCode();
        return p == null ? "" : p.trim();
    }
    private int nilIdx(boolean inter, boolean registered) { return (inter ? 2 : 0) + (registered ? 0 : 1); }
    private String lineType(TaxInvoice inv, TaxInvoiceLine l) {
        String t = norm(l.getGstSupplyType()), it = norm(inv.getSupplyType());
        if (t == null || ("TAXABLE".equals(t) && it != null && !"TAXABLE".equals(it))) t = it == null ? "TAXABLE" : it;
        return t;
    }
    private boolean isSac(String code) { return code != null && code.startsWith("99"); }
    private String norm(String s) { return s == null || s.isBlank() ? null : s.trim().toUpperCase(Locale.ROOT); }
    private boolean notBlank(String s) { return s != null && !s.isBlank(); }
    private boolean blank(String s) { return !notBlank(s); }
    private boolean isCredit(CreditDebitNote x) { return x.getNoteType() == NoteType.CREDIT || x.getNoteType() == NoteType.CREDIT_NOTE; }
    private TaxAmounts sum(List<RateAmt> items, BigDecimal sign) {
        TaxAmounts t = zero();
        for (RateAmt i : items) t = add(t, scale(i.amounts(), sign));
        return t;
    }
    private TaxInvoice orig(Long id, Map<Long, TaxInvoice> cache) {
        return cache.computeIfAbsent(id, k -> invoiceRepo.findById(k).orElse(null));
    }
    private List<CreditDebitNote> notesOf(LocalDate from, LocalDate to, InvoiceStatus st, GSTRegistration reg, Map<Long, TaxInvoice> cache) {
        return noteRepo.findByNoteDateBetweenAndStatus(from, to, st).stream().filter(nt -> {
            TaxInvoice o = orig(nt.getOriginalInvoiceId(), cache);
            return o != null && "SALES".equalsIgnoreCase(o.getTransactionType()) && reg.getGstin().equalsIgnoreCase(o.getSupplierGSTIN());
        }).toList();
    }
    private List<String> noteNos(List<CreditDebitNote> a, List<CreditDebitNote> b, boolean credit) {
        List<String> r = new ArrayList<>();
        for (CreditDebitNote x : a) if (isCredit(x) == credit) r.add(x.getNoteNumber());
        for (CreditDebitNote x : b) if (isCredit(x) == credit) r.add(x.getNoteNumber());
        return r;
    }
    private DocRow doc(String type, List<String> numbers, int cancelled) {
        List<String> s = new ArrayList<>(numbers);
        Collections.sort(s);   // lexical order; verify for number series without zero padding
        return new DocRow(type, s.isEmpty() ? "" : s.get(0), s.isEmpty() ? "" : s.get(s.size() - 1), s.size(), cancelled);
    }
    private List<HsnRow> hsnRows(Acc acc, boolean b2b) {
        return acc.amt.entrySet().stream().filter(e -> e.getKey().b2b() == b2b).map(e -> {
            HKey k = e.getKey(); TaxAmounts a = e.getValue();
            return new HsnRow(k.code(), acc.desc.getOrDefault(k, ""), k.uqc(), k.rate(), acc.qty.get(k), a.taxable().add(a.totalTax()), a);
        }).sorted(Comparator.comparing(HsnRow::code).thenComparing(HsnRow::rate)).toList();
    }
}