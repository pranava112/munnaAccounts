package com.vpm.Accounts;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import com.vpm.Accounts.Entity.*;
import com.vpm.Accounts.Repository.*;
import com.vpm.Accounts.Service.JournalEntryService;
import com.vpm.Accounts.security.TenantContext;

@SpringBootTest
class BillSettlementIntegrationTest {
    @Autowired JournalEntryService journals;
    @Autowired com.vpm.Accounts.Service.InvoiceDocumentService documents;
    @Autowired com.vpm.Accounts.Repository.GST.TaxInvoiceRepository taxInvoices;
    @Autowired com.vpm.Accounts.Repository.GST.GSTRegistrationRepository registrations;
    @Autowired JournalEntryRepository journalRepo;
    @Autowired SaleRepository sales;
    @Autowired PurchaseRepository purchases;
    @Autowired AccountRepository accounts;
    @Autowired FinancialYearRepository years;
    @Autowired AccountingPeriodRepository periods;
    @AfterEach void clearTenant() { TenantContext.clear(); }

    @Test void voucherAndAllocationPersistTogetherAndReverseOnEditAndDelete() {
        TenantContext.set(81001L);
        LocalDate date = LocalDate.of(2026, 10, 29);
        FinancialYear year = new FinancialYear(); year.setName("Settlement test year");
        year.setStartDate(date.withDayOfYear(1)); year.setEndDate(LocalDate.of(2026, 12, 31));
        year.setStatus(FinancialYear.Status.OPEN); year = years.save(year);
        AccountingPeriod period = new AccountingPeriod(); period.setName("Settlement test period");
        period.setFinancialYear(year); period.setStartDate(year.getStartDate()); period.setEndDate(year.getEndDate());
        period.setCode("SETTLEMENT-TEST"); period.setStatus(AccountingPeriod.Status.OPEN); periods.save(period);
        Account party = account("Settlement customer", AccountType.DEBTORS);
        Account cash = account("Settlement cash", AccountType.ASSET);
        Sale bill = new Sale(); bill.setDate(date); bill.setCustomerName(party.getName());
        bill.setVoucherNumber("SV-settlement-test"); bill.setGrandTotal(new BigDecimal("118")); bill = sales.save(bill);
        com.vpm.Accounts.Entity.GST.GSTRegistration issuer = new com.vpm.Accounts.Entity.GST.GSTRegistration();
        issuer.setLegalName("Invoice test business"); issuer.setGstin("29ABCDE1234F1Z5"); issuer.setActive(true); registrations.save(issuer);
        com.vpm.Accounts.Entity.GST.TaxInvoice tax = new com.vpm.Accounts.Entity.GST.TaxInvoice();
        tax.setSourceType("SALE"); tax.setSourceId(bill.getId()); tax.setInvoiceNumber(bill.getVoucherNumber()); tax.setInvoiceDate(date);
        tax.setSupplierGSTIN(issuer.getGstin()); tax.setTaxableAmount(new BigDecimal("100"));
        tax.setCgst(new BigDecimal("9")); tax.setSgst(new BigDecimal("9")); tax.setTotalTax(new BigDecimal("18")); tax.setGrandTotal(new BigDecimal("118"));
        com.vpm.Accounts.Entity.GST.TaxInvoiceLine taxLine = new com.vpm.Accounts.Entity.GST.TaxInvoiceLine();
        taxLine.setInvoice(tax); taxLine.setDescription("Historical book"); taxLine.setHsnSacCode("4901"); taxLine.setGstRate(new BigDecimal("18")); tax.getLines().add(taxLine);
        taxInvoices.save(tax);
        JournalEntry request = receipt(party, cash, bill, "30", date); request.setRequestId("invoice-settlement-retry-test");
        JournalEntry saved = journals.saveJournalEntry(request);
        assertTrue(saved.getVoucherNumber().matches("RV-2026-[0-9]{6,}"));
        JournalEntry retry = receipt(party, cash, bill, "30", date); retry.setRequestId(request.getRequestId());
        assertEquals(saved.getId(), journals.saveJournalEntry(retry).getId());
        JournalEntry changedRetry = receipt(party, cash, bill, "40", date); changedRetry.setRequestId(request.getRequestId());
        assertThrows(IllegalArgumentException.class, () -> journals.saveJournalEntry(changedRetry));
        java.util.Map<String, Object> document = documents.document("SALE", bill.getId());
        assertEquals(saved.getId(), ((java.util.List<java.util.Map<String, Object>>) document.get("settlements")).get(0).get("id"));
        assertEquals(new BigDecimal("18.00"), ((com.vpm.Accounts.Entity.GST.TaxInvoice) document.get("taxInvoice")).getTotalTax());
        assertEquals("Invoice test business", ((com.vpm.Accounts.Entity.GST.GSTRegistration) document.get("issuer")).getLegalName());
        assertEquals(1, ((com.vpm.Accounts.Entity.GST.TaxInvoice) document.get("taxInvoice")).getLines().size());
        assertNull(document.get("journalEntryId"), "Preview must work for legacy source invoices without journal links");
        long journalCount = journalRepo.count();
        Sale savedBill = bill;
        assertThrows(IllegalArgumentException.class, () -> journals.saveJournalEntry(receipt(party, cash, savedBill, "200", date)));
        assertEquals(journalCount, journalRepo.count(), "A failed allocation must not leave a voucher behind");
        assertMoney("88", sales.findById(bill.getId()).orElseThrow().getOutstandingAmount());
        assertEquals(1, journalRepo.findById(saved.getId()).orElseThrow().getBillAllocations().size());

        // A failed journal insert must roll back its invoice adjustment too.
        JournalEntry duplicate = receipt(party, cash, bill, "20", date);
        duplicate.setVoucherNumber(saved.getVoucherNumber());
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> journals.saveJournalEntry(duplicate));
        assertMoney("88", sales.findById(bill.getId()).orElseThrow().getOutstandingAmount());

        journals.updateJournalEntry(saved.getId(), receipt(party, cash, bill, "60", date));
        assertMoney("58", sales.findById(bill.getId()).orElseThrow().getOutstandingAmount());
        journals.deleteEntry(saved.getId());
        assertMoney("118", sales.findById(bill.getId()).orElseThrow().getOutstandingAmount());
        assertNull(sales.findById(bill.getId()).orElseThrow().getSettlementReference());
        assertTrue(((java.util.List<?>) documents.document("SALE", bill.getId()).get("settlements")).isEmpty());
        Account supplier = account("Settlement supplier", AccountType.CREDITORS);
        Purchase purchase = new Purchase(); purchase.setDate(date); purchase.setSupplierName(supplier.getName());
        purchase.setVoucherNumber("PURV-source-without-journal"); purchase.setGrandTotal(new BigDecimal("236")); purchase = purchases.save(purchase);
        JournalEntry payment = new JournalEntry(); payment.setEntryDate(date); payment.setVoucherType("PAYMENT");
        JournalEntryLine supplierLine = new JournalEntryLine(); supplierLine.setAccount(supplier); supplierLine.setDebit(new BigDecimal("70")); supplierLine.setCredit(BigDecimal.ZERO);
        JournalEntryLine cashLine = new JournalEntryLine(); cashLine.setAccount(cash); cashLine.setDebit(BigDecimal.ZERO); cashLine.setCredit(new BigDecimal("70"));
        payment.setLines(List.of(supplierLine, cashLine));
        BillAllocation allocation = new BillAllocation(); allocation.setBillType("PURCHASE"); allocation.setBillId(purchase.getId()); allocation.setAmount(new BigDecimal("70")); payment.setBillAllocations(List.of(allocation));
        JournalEntry postedPayment = journals.saveJournalEntry(payment);
        assertTrue(postedPayment.getVoucherNumber().matches("PV-2026-[0-9]{6,}"));
        java.util.Map<String, Object> purchaseDocument = documents.document("PURCHASE", purchase.getId());
        assertMoney("166", ((Purchase) purchaseDocument.get("invoice")).getOutstandingAmount());
        assertEquals(1, ((java.util.List<?>) purchaseDocument.get("settlements")).size());
        journals.deleteEntry(postedPayment.getId());
        assertMoney("236", ((Purchase) documents.document("PURCHASE", purchase.getId()).get("invoice")).getOutstandingAmount());
    }
    private Account account(String name, AccountType type) {
        Account a = new Account(); a.setName(name); a.setType(type); return accounts.save(a);
    }
    private JournalEntry receipt(Account party, Account cash, Sale bill, String amount, LocalDate date) {
        JournalEntry entry = new JournalEntry(); entry.setEntryDate(date); entry.setVoucherType("RECEIPT");
        JournalEntryLine debit = new JournalEntryLine(); debit.setAccount(cash); debit.setDebit(new BigDecimal(amount)); debit.setCredit(BigDecimal.ZERO);
        JournalEntryLine credit = new JournalEntryLine(); credit.setAccount(party); credit.setDebit(BigDecimal.ZERO); credit.setCredit(new BigDecimal(amount));
        entry.setLines(List.of(debit, credit));
        BillAllocation allocation = new BillAllocation(); allocation.setBillType("SALE"); allocation.setBillId(bill.getId()); allocation.setAmount(new BigDecimal(amount));
        entry.setBillAllocations(List.of(allocation)); return entry;
    }
    private void assertMoney(String expected, BigDecimal actual) { assertEquals(0, new BigDecimal(expected).compareTo(actual)); }
}
