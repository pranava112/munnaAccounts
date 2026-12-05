package com.vpm.Accounts.Service;

import com.vpm.Accounts.Entity.Account;
import com.vpm.Accounts.Entity.AccountType;
import com.vpm.Accounts.Entity.Purchase;
import com.vpm.Accounts.Repository.AccountRepository;
import com.vpm.Accounts.Repository.JournalEntryLineRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PurchaseAccountingTest {
    @Test
    void availableSupplierCreditUsesOnlyPositiveSupplierDebitBalance() {
        PurchaseService service = new PurchaseService();
        AccountRepository accounts = mock(AccountRepository.class);
        JournalEntryLineRepository journalLines = mock(JournalEntryLineRepository.class);
        ReflectionTestUtils.setField(service, "accountRepo", accounts);
        ReflectionTestUtils.setField(service, "journalLineRepo", journalLines);

        Account supplier = new Account();
        supplier.setId(17L);
        supplier.setName("Supplier");
        supplier.setType(AccountType.CREDITORS);
        when(accounts.findFirstByNameIgnoreCase("Supplier"))
                .thenReturn(Optional.of(supplier));
        when(journalLines.findDebitBalanceByAccountId(17L))
                .thenReturn(new BigDecimal("1250.50"));

        assertEquals(new BigDecimal("1250.50"),
                service.getAvailableSupplierCredit("Supplier"));
    }

    @Test
    void purchaseOutstandingAndStatusIncludeAppliedSupplierCredit() {
        Purchase purchase = new Purchase();
        purchase.setGrandTotal(new BigDecimal("10000.00"));
        purchase.setCashPaid(new BigDecimal("2000.00"));
        purchase.setSettledAmount(new BigDecimal("3000.00"));
        purchase.setCreditAppliedAmount(new BigDecimal("5000.00"));

        assertEquals(0, purchase.getOutstandingAmount().compareTo(BigDecimal.ZERO));
        assertEquals("PAID", purchase.getPaymentStatus());
    }
}
