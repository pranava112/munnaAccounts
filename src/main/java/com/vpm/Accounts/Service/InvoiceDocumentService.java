package com.vpm.Accounts.Service;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import com.vpm.Accounts.Entity.*;
import com.vpm.Accounts.Entity.GST.*;
import com.vpm.Accounts.Repository.*;
import com.vpm.Accounts.Repository.GST.*;

/** Reads the saved invoice, historical taxes and allocations without changing accounting records. */
@Service
public class InvoiceDocumentService {
    @org.springframework.beans.factory.annotation.Autowired
    private EInvoiceRecordRepository eInvoices;
    @org.springframework.beans.factory.annotation.Autowired
    private EWayBillRecordRepository eWayBills;
    private final SaleRepository sales;
    private final PurchaseRepository purchases;
    private final AccountRepository accounts;
    private final JournalEntryRepository journals;
    private final TaxInvoiceRepository taxes;
    private final GSTRegistrationRepository registrations;
    private final CreditDebitNoteRepository returnNotes;

    public InvoiceDocumentService(SaleRepository sales, PurchaseRepository purchases, AccountRepository accounts,
            JournalEntryRepository journals, TaxInvoiceRepository taxes, GSTRegistrationRepository registrations,
            CreditDebitNoteRepository returnNotes) {
        this.sales = sales; this.purchases = purchases; this.accounts = accounts;
        this.journals = journals; this.taxes = taxes; this.registrations = registrations;
        this.returnNotes = returnNotes;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> document(String billType, Long id) {
        String type = billType.toUpperCase(Locale.ROOT);
        Object bill;
        String partyName;
        String voucher;
        if (type.equals("SALE")) {
            Sale sale = sales.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Sales invoice not found"));
            bill = sale; partyName = sale.getCustomerName(); voucher = sale.getVoucherNumber();
        } else if (type.equals("PURCHASE")) {
            Purchase purchase = purchases.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Purchase invoice not found"));
            bill = purchase; partyName = purchase.getSupplierName(); voucher = purchase.getVoucherNumber();
        } else throw new IllegalArgumentException("Bill type must be SALE or PURCHASE");

        TaxInvoice tax = taxes.findBySourceTypeAndSourceId(type, id).orElse(null);
        if (tax != null) tax.getLines().size(); // Load historical line rates inside the read transaction.
        String companyGstin = tax == null ? null : type.equals("SALE") ? tax.getSupplierGSTIN() : tax.getCustomerGSTIN();
        GSTRegistration issuer = companyGstin == null ? null : registrations.findByGstin(companyGstin).orElse(null);
        if (issuer == null && tax == null) {
            List<GSTRegistration> active = registrations.findAllByActiveTrue();
            if (active.size() == 1) issuer = active.get(0);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("billType", type);
        result.put("invoice", bill);
        result.put("party", partyName == null ? null : accounts.findFirstByNameIgnoreCase(partyName).orElse(null));
        result.put("issuer", issuer);
        result.put("taxInvoice", tax);
        result.put("eInvoice",tax==null?null:eInvoices.findByInvoiceId(tax.getId()).orElse(null));
        result.put("eWayBill",tax==null?null:eWayBills.findByInvoiceId(tax.getId()).orElse(null));
        result.put("journalEntryId", voucher == null ? null : journals.findFirstByVoucherNumberIgnoreCase(voucher.trim()).map(JournalEntry::getId).orElse(null));
        result.put("settlements", journals.findBillSettlements(type, id).stream().map(entry -> settlement(entry, type, id)).toList());
        List<CreditDebitNote> confirmedReturns = tax == null
                ? List.of()
                : returnNotes.findByOriginalInvoiceId(tax.getId());
        result.put("returns", confirmedReturns.stream()
                .filter(note -> note.getStatus() == com.vpm.Accounts.Enum.InvoiceStatus.CONFIRMED)
                .filter(note -> type.equals("SALE")
                        ? "SALES".equalsIgnoreCase(note.getTransactionType())
                        : "PURCHASE".equalsIgnoreCase(note.getTransactionType()))
                .map(note -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", note.getId());
                    row.put("noteNumber", note.getNoteNumber());
                    row.put("noteDate", note.getNoteDate());
                    row.put("reason", note.getReason());
                    row.put("taxableAmount", note.getTaxableAmount());
                    row.put("total", note.getTotal());
                    row.put("lines", note.getLines().stream().map(line -> Map.of(
                            "description", line.getDescription() == null ? "" : line.getDescription(),
                            "quantity", line.getQuantity() == null ? BigDecimal.ZERO : line.getQuantity(),
                            "total", line.getTaxableAmount() == null ? BigDecimal.ZERO : line.getTaxableAmount()
                                    .add(line.getCgst() == null ? BigDecimal.ZERO : line.getCgst())
                                    .add(line.getSgst() == null ? BigDecimal.ZERO : line.getSgst())
                                    .add(line.getIgst() == null ? BigDecimal.ZERO : line.getIgst())
                                    .add(line.getCess() == null ? BigDecimal.ZERO : line.getCess()))).toList());
                    return row;
                })
                .toList());
        return result;
    }

    private Map<String, Object> settlement(JournalEntry entry, String type, Long id) {
        BigDecimal amount = entry.getBillAllocations().stream()
                .filter(a -> type.equals(a.getBillType()) && id.equals(a.getBillId()))
                .map(BillAllocation::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", entry.getId()); row.put("voucherNumber", entry.getVoucherNumber());
        row.put("voucherType", entry.getVoucherType()); row.put("date", entry.getEntryDate());
        row.put("amount", amount); row.put("description", entry.getDescription());
        row.put("ledgers", entry.getLines().stream().map(line -> Map.of(
                "name", line.getAccount().getName(), "debit", line.getDebit() == null ? BigDecimal.ZERO : line.getDebit(), "credit", line.getCredit() == null ? BigDecimal.ZERO : line.getCredit())).toList());
        return row;
    }
}
