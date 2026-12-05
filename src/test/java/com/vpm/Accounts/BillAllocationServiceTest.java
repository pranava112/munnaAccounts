package com.vpm.Accounts;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.vpm.Accounts.Entity.*;
import com.vpm.Accounts.Repository.*;
import com.vpm.Accounts.Service.BillAllocationService;

class BillAllocationServiceTest {
    private final SaleRepository sales = mock(SaleRepository.class);
    private final PurchaseRepository purchases = mock(PurchaseRepository.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final BillAllocationService service = new BillAllocationService(sales, purchases, accounts);

    private JournalEntry voucher(String type, String billType, String amount) {
        Account party = new Account(); party.setId(10L); party.setName("Party");
        when(accounts.findFirstByNameIgnoreCase("Party")).thenReturn(Optional.of(party));
        JournalEntryLine line = new JournalEntryLine(); line.setAccount(party);
        line.setDebit(new BigDecimal("PURCHASE".equals(billType) ? amount : "0"));
        line.setCredit(new BigDecimal("SALE".equals(billType) ? amount : "0"));
        BillAllocation allocation = new BillAllocation(); allocation.setBillType(billType);
        allocation.setBillId(1L); allocation.setAmount(new BigDecimal(amount));
        JournalEntry entry = new JournalEntry(); entry.setVoucherType(type); entry.setVoucherNumber("PV-test");
        entry.setLines(List.of(line)); entry.setBillAllocations(List.of(allocation));
        return entry;
    }
    private Sale sale() {
        Sale sale = new Sale(); sale.setCustomerName("Party"); sale.setGrandTotal(new BigDecimal("100"));
        sale.setCashPaid(new BigDecimal("20")); when(sales.findForSettlement(1L)).thenReturn(Optional.of(sale)); return sale;
    }
    @Test void partialReceiptReducesOutstandingAndLinksVoucher() {
        Sale sale = sale(); service.apply(voucher("RECEIPT", "SALE", "30"), false);
        assertEquals(0, new BigDecimal("50").compareTo(sale.getOutstandingAmount()));
        assertEquals("PARTIAL", sale.getPaymentStatus()); assertEquals("PV-test", sale.getSettlementReference());
        assertEquals(new BigDecimal("20"), sale.getCashPaid(), "Original invoice cash posting must stay unchanged");
    }
    @Test void fullReceiptMarksPaid() {
        Sale sale = sale(); service.apply(voucher("RECEIPT", "SALE", "80"), false);
        assertEquals("PAID", sale.getPaymentStatus());
    }
    @Test void paymentSettlesSupplierBill() {
        Purchase purchase = new Purchase(); purchase.setSupplierName("Party"); purchase.setGrandTotal(new BigDecimal("100"));
        when(purchases.findForSettlement(1L)).thenReturn(Optional.of(purchase));
        service.apply(voucher("PAYMENT", "PURCHASE", "100"), false);
        assertEquals("PAID", purchase.getPaymentStatus());
    }
    @Test void journalDiscountCanSettleCustomerBill() {
        Sale sale = sale(); service.apply(voucher("JOURNAL", "SALE", "10"), false);
        assertEquals(0, new BigDecimal("70").compareTo(sale.getOutstandingAmount()));
    }
    @Test void rejectsOverpaymentWithoutChangingInvoice() {
        Sale sale = sale(); assertThrows(IllegalArgumentException.class, () -> service.apply(voucher("RECEIPT", "SALE", "81"), false));
        assertEquals(0, sale.getSettledAmount().signum());
    }
    @Test void rejectsAllocationBeyondPartyLedgerCredit() {
        sale(); JournalEntry entry = voucher("RECEIPT", "SALE", "50");
        entry.getLines().get(0).setCredit(new BigDecimal("20"));
        assertThrows(IllegalArgumentException.class, () -> service.apply(entry, false));
    }
    @Test void reversalRestoresDuesAndKeepsOtherVoucherReferences() {
        Sale sale = sale(); JournalEntry first = voucher("RECEIPT", "SALE", "20"); service.apply(first, false);
        JournalEntry second = voucher("RECEIPT", "SALE", "10"); second.setVoucherNumber("RV-second"); service.apply(second, false);
        service.apply(first, true);
        assertEquals(0, new BigDecimal("70").compareTo(sale.getOutstandingAmount()));
        assertEquals("RV-second", sale.getSettlementReference());
    }
    @Test void rejectsPaymentAgainstCustomerBill() {
        JournalEntry entry = voucher("PAYMENT", "SALE", "10");
        assertThrows(IllegalArgumentException.class, () -> service.apply(entry, false));
    }
}
