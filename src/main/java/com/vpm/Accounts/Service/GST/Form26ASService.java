package com.vpm.Accounts.Service.GST;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vpm.Accounts.Entity.GST.Form26ASLine;
import com.vpm.Accounts.Entity.GST.TdsTransaction;
import com.vpm.Accounts.Repository.GST.Form26ASLineRepository;
import com.vpm.Accounts.Repository.GST.TdsTransactionRepository;

/** NEW: Form 26AS / AIS reconciliation against TDS-receivable books (deductor TAN + section). */
@Service
@Transactional(readOnly = true)
public class Form26ASService {
    private static final BigDecimal TOL = new BigDecimal("1.00");
    private final Form26ASLineRepository lines;
    private final TdsTransactionRepository txns;

    public Form26ASService(Form26ASLineRepository lines, TdsTransactionRepository txns) { this.lines = lines; this.txns = txns; }

    public record Row(String deductorTan, String section, BigDecimal booksTds, BigDecimal form26asTds, BigDecimal difference, String status) {}
    private record Key(String tan, String section) {}

    /** Re-importing replaces the stored snapshot for that financial year. */
    @Transactional
    public int importLines(int fyStart, List<Form26ASLine> rows) {
        if (rows == null || rows.isEmpty() || rows.size() > 50000) throw new IllegalArgumentException("Import 1 to 50000 rows");
        for (Form26ASLine r : rows) {
            if (r.getDeductorTan() == null || !r.getDeductorTan().trim().toUpperCase().matches("[A-Z]{4}[0-9]{5}[A-Z]"))
                throw new IllegalArgumentException("Invalid deductor TAN: " + r.getDeductorTan());
            if (r.getSection() == null || r.getSection().isBlank()) throw new IllegalArgumentException("Section is required");
            if (r.getTaxDeducted() == null || r.getTaxDeducted().signum() < 0) throw new IllegalArgumentException("Tax deducted must be >= 0");
        }
        lines.deleteAll(lines.findByFyStart(fyStart));
        for (Form26ASLine r : rows) {
            Form26ASLine x = new Form26ASLine();
            x.setFyStart(fyStart); x.setDeductorTan(r.getDeductorTan().trim().toUpperCase()); x.setDeductorName(r.getDeductorName());
            x.setSection(r.getSection().trim().toUpperCase()); x.setTransactionDate(r.getTransactionDate());
            x.setAmountPaid(r.getAmountPaid()); x.setTaxDeducted(r.getTaxDeducted()); x.setTaxDeposited(r.getTaxDeposited());
            x.setBookingStatus(r.getBookingStatus());
            lines.save(x);
        }
        return rows.size();
    }

    public List<Row> reconcile(int fyStart) {
        Map<Key, BigDecimal> books = new TreeMap<>(Comparator.comparing(Key::tan).thenComparing(Key::section));
        Map<Key, BigDecimal> as26 = new TreeMap<>(Comparator.comparing(Key::tan).thenComparing(Key::section));
        for (TdsTransaction t : txns.findByTypeAndTransactionDateBetweenOrderByTransactionDateDesc("TDS", LocalDate.of(fyStart, 4, 1), LocalDate.of(fyStart + 1, 3, 31))) {
            if (!"RECEIVABLE".equalsIgnoreCase(t.getDirection())) continue;
            books.merge(new Key(t.getCollectorTan() == null ? "UNKNOWN" : t.getCollectorTan().toUpperCase(),
                    t.getSection() == null ? "UNKNOWN" : t.getSection().toUpperCase()), t.getTaxAmount(), BigDecimal::add);
        }
        for (Form26ASLine l : lines.findByFyStart(fyStart))
            as26.merge(new Key(l.getDeductorTan(), l.getSection()), l.getTaxDeducted(), BigDecimal::add);
        Set<Key> all = new TreeSet<>(Comparator.comparing(Key::tan).thenComparing(Key::section));
        all.addAll(books.keySet()); all.addAll(as26.keySet());
        List<Row> out = new ArrayList<>();
        for (Key k : all) {
            BigDecimal b = books.getOrDefault(k, BigDecimal.ZERO), a = as26.getOrDefault(k, BigDecimal.ZERO), d = b.subtract(a);
            String st = !books.containsKey(k) ? "MISSING_IN_BOOKS" : !as26.containsKey(k) ? "MISSING_IN_26AS"
                    : d.abs().compareTo(TOL) <= 0 ? "MATCHED" : d.signum() > 0 ? "BOOKS_HIGHER_CREDIT_AT_RISK" : "BOOKS_LOWER_UNRECORDED_CREDIT";
            out.add(new Row(k.tan(), k.section(), b, a, d, st));
        }
        return out;
    }
}