package com.vpm.Accounts.Service.GST;

import com.vpm.Accounts.Entity.GST.*;
import com.vpm.Accounts.Entity.CreditDebitNote;
import com.vpm.Accounts.Enum.*;
import com.vpm.Accounts.Entity.Product;
import com.vpm.Accounts.Repository.GST.*;
import com.vpm.Accounts.Repository.ProductRepository;
import com.vpm.Accounts.DTO.GST.ReportDtos.TaxAmounts;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

@Service
@Transactional(readOnly = true)
public class GSTReportDataService {
    private final TaxInvoiceRepository invoices;
    private final CreditDebitNoteRepository notes;
    private final GSTRegistrationRepository registrations;
    private final TenantTaxSettingsRepository settings;
    private final ProductRepository products;
    public GSTReportDataService(TaxInvoiceRepository invoices, CreditDebitNoteRepository notes,
            GSTRegistrationRepository registrations, TenantTaxSettingsRepository settings,
            ProductRepository products) {
        this.invoices = invoices; this.notes = notes; this.registrations = registrations;
        this.settings = settings; this.products = products;
    }
    public static BigDecimal n(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }
    public static TaxAmounts zero() { return new TaxAmounts(n(null),n(null),n(null),n(null),n(null)); }
    public static TaxAmounts add(TaxAmounts a, TaxAmounts b) {
        return new TaxAmounts(a.taxable().add(b.taxable()), a.cgst().add(b.cgst()),
                a.sgst().add(b.sgst()), a.igst().add(b.igst()), a.cess().add(b.cess()));
    }
    public static TaxAmounts scale(TaxAmounts a, BigDecimal s) {
        return new TaxAmounts(a.taxable().multiply(s),a.cgst().multiply(s),a.sgst().multiply(s),a.igst().multiply(s),a.cess().multiply(s));
    }
    public static TaxAmounts normalizedIntraStateTax(TaxAmounts amounts) {
        if (amounts == null || n(amounts.igst()).signum() != 0) return amounts == null ? zero() : amounts;
        BigDecimal cgstAndSgst = n(amounts.cgst()).add(n(amounts.sgst()));
        if (cgstAndSgst.signum() == 0) return amounts;
        BigDecimal[] split = GSTCalculationService.splitIntraStateTax(cgstAndSgst);
        return new TaxAmounts(n(amounts.taxable()), split[0], split[1], n(amounts.igst()), n(amounts.cess()));
    }
    public void enabled() {
        if (!settings.findFirstByOrderByIdAsc().map(TenantTaxSettings::isGstEnabled).orElse(false))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Enable GST in Settings first");
    }
    public GSTRegistration registration(Long id) {
        enabled();
        List<GSTRegistration> all = registrations.findAll();
        if (id != null) return all.stream().filter(r -> id.equals(r.getId())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"GST registration not found"));
        List<GSTRegistration> active = all.stream().filter(GSTRegistration::isActive).toList();
        if (active.size() != 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Select a GST registration");
        return active.get(0);
    }
    public record Entry(Long invoiceId, String direction, String number, LocalDate date,
            String partyGstin, String partyName, String pos, String partyStateCode, String supplyType, boolean reverseCharge,
            String code, String description, String uqc, BigDecimal rate, BigDecimal cessRate, BigDecimal quantity,
            TaxAmounts amounts, boolean adjustment) {}
    public List<TaxInvoice> invoices(LocalDate from, LocalDate to, Long registrationId) {
        if (from == null || to == null || from.isAfter(to)) throw new IllegalArgumentException("Invalid GST date range");
        GSTRegistration registration = registration(registrationId);
        return invoices.findByInvoiceDateBetweenAndStatusIn(from,to,List.of(InvoiceStatus.CONFIRMED,
                InvoiceStatus.E_INVOICE_GENERATED,InvoiceStatus.E_WAY_BILL_GENERATED)).stream()
            .filter(i -> belongs(i,registration.getGstin())).toList();
    }
    private boolean belongs(TaxInvoice i, String gstin) {
        if (gstin == null) return false;
        if ("PURCHASE".equalsIgnoreCase(i.getTransactionType()))
            return gstin.equalsIgnoreCase(i.getCustomerGSTIN());
        return gstin.equalsIgnoreCase(i.getSupplierGSTIN());
    }
    public List<Entry> entries(LocalDate from, LocalDate to, Long registrationId) {
        GSTRegistration r = registration(registrationId);
        List<Entry> result = new ArrayList<>();
        List<TaxInvoice> periodInvoices = invoices(from,to,r.getId());
        List<CreditDebitNote> periodNotes = notes.findByNoteDateBetweenAndStatus(from,to,InvoiceStatus.CONFIRMED);
        Set<Long> productIds = new HashSet<>();
        for (TaxInvoice invoice : periodInvoices) {
            if (invoice.getLines() != null) {
                invoice.getLines().stream().map(TaxInvoiceLine::getProductId)
                        .filter(Objects::nonNull).forEach(productIds::add);
            }
        }
        for (CreditDebitNote note : periodNotes) {
            if (note.getLines() != null) {
                note.getLines().stream().map(CreditDebitNoteLine::getProductId)
                        .filter(Objects::nonNull).forEach(productIds::add);
            }
        }
        Map<Long, String> productUqcs = products.findAllById(productIds).stream()
                .filter(product -> product.getGstUqc() != null && !product.getGstUqc().isBlank())
                .collect(java.util.stream.Collectors.toMap(Product::getId, Product::getGstUqc, (first, ignored) -> first));
        for (TaxInvoice i : periodInvoices) {
            if (i.getLines() == null || i.getLines().isEmpty()) {
                TaxAmounts normalized = normalizedIntraStateTax(
                        new TaxAmounts(n(i.getTaxableAmount()),n(i.getCgst()),n(i.getSgst()),n(i.getIgst()),n(i.getCess())));
                result.add(entry(i,i.getInvoiceNumber(),i.getInvoiceDate(),null,null,null,null,null,
                        i.getSupplyType(),BigDecimal.ZERO,normalized,false));
                continue;
            }
            for (TaxInvoiceLine l : i.getLines()) {
                TaxAmounts normalized = normalizedIntraStateTax(
                        new TaxAmounts(n(l.getTaxableAmount()),n(l.getCgst()),n(l.getSgst()),n(l.getIgst()),n(l.getCess())));
                result.add(entry(i,i.getInvoiceNumber(),i.getInvoiceDate(),
                    l.getHsnSacCode(),l.getDescription(),resolveUqc(l.getGstUqc(),l.getProductId(),productUqcs),
                    l.getGstRate(),l.getCessRate(),supplyType(i,l),n(l.getQuantity()),
                    normalized,false));
            }
        }
        // Notes belong to their own reporting date, even when the invoice is from an earlier period.
        for (CreditDebitNote note : periodNotes) {
            TaxInvoice original = invoices.findById(note.getOriginalInvoiceId()).filter(i->com.vpm.Accounts.security.TenantContext.get()==null || com.vpm.Accounts.security.TenantContext.require().equals(i.getTenantId())).orElseThrow(() ->
                    new IllegalStateException("Original GST invoice missing for " + note.getNoteNumber()));
            if (!belongs(original,r.getGstin())) continue;
            boolean purchase = "PURCHASE".equalsIgnoreCase(original.getTransactionType());
            boolean credit = note.getNoteType() == NoteType.CREDIT || note.getNoteType() == NoteType.CREDIT_NOTE;
            // Credit notes reduce the relevant supply/ITC; debit notes increase it.
            BigDecimal sign = credit ? BigDecimal.ONE.negate() : BigDecimal.ONE;
            for (CreditDebitNoteLine l : note.getLines()) {
                TaxInvoiceLine originalLine = original.getLines().stream()
                        .filter(v -> Objects.equals(v.getId(), l.getOriginalInvoiceLineId()))
                        .findFirst().orElse(null);
                String uqc = originalLine == null ? null : originalLine.getGstUqc();
                if (uqc == null || uqc.isBlank()) uqc = productUqcs.get(l.getProductId());
                result.add(entry(original,note.getNoteNumber(),note.getNoteDate(),
                        l.getHsnSacCode(),l.getDescription(),uqc,l.getGstRate(),l.getCessRate(),
                        originalLine == null ? normalizeSupplyType(original.getSupplyType()) : supplyType(original,originalLine),
                        n(l.getQuantity()).multiply(sign),
                        scale(normalizedIntraStateTax(new TaxAmounts(n(l.getTaxableAmount()),n(l.getCgst()),n(l.getSgst()),n(l.getIgst()),n(l.getCess()))),sign),true));
            }
        }
        return result;
    }
    private String supplyType(TaxInvoice invoice,TaxInvoiceLine line) {
        String lineType=normalizeSupplyType(line.getGstSupplyType());
        String invoiceType=normalizeSupplyType(invoice.getSupplyType());
        if ("TAXABLE".equals(lineType) && invoiceType!=null && !"TAXABLE".equals(invoiceType)) return invoiceType;
        return lineType==null ? (invoiceType==null ? "TAXABLE" : invoiceType) : lineType;
    }
    private String normalizeSupplyType(String supplyType) {
        return supplyType==null || supplyType.isBlank() ? null : supplyType.trim().toUpperCase(Locale.ROOT);
    }
    private Entry entry(TaxInvoice i,String number,LocalDate date,String code,String description,String uqc,
            BigDecimal rate,BigDecimal cessRate,String supplyType,
            BigDecimal qty,TaxAmounts amounts,boolean adjustment) {
        boolean purchase = "PURCHASE".equalsIgnoreCase(i.getTransactionType());
        String type = normalizeSupplyType(supplyType);
        if (type == null) type=normalizeSupplyType(i.getSupplyType());
        if (type == null) type="TAXABLE";
        return new Entry(i.getId(),i.getTransactionType(),number,date,purchase ? i.getSupplierGSTIN() : i.getCustomerGSTIN(),
                i.getCustomerName(),i.getPlaceOfSupply(),purchase ? i.getSupplierStateCode() : i.getCustomerStateCode(),
                type,i.isReverseCharge(),code,description,
                (uqc == null || uqc.isBlank()) ? null : GSTUnitOfQuantity.normalize(uqc),
                n(rate),n(cessRate),qty,amounts,adjustment);
    }

    private String resolveUqc(String lineUqc,Long productId,Map<Long,String> productUqcs) {
        if (lineUqc != null && !lineUqc.isBlank()) return GSTUnitOfQuantity.normalize(lineUqc);
        String productUqc = productUqcs.get(productId);
        return productUqc == null || productUqc.isBlank() ? null : GSTUnitOfQuantity.normalize(productUqc);
    }
}
