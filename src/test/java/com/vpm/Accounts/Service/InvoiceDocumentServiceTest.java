package com.vpm.Accounts.Service;

import com.vpm.Accounts.Entity.CreditDebitNote;
import com.vpm.Accounts.Entity.Sale;
import com.vpm.Accounts.Entity.GST.TaxInvoice;
import com.vpm.Accounts.Enum.InvoiceStatus;
import com.vpm.Accounts.Repository.AccountRepository;
import com.vpm.Accounts.Repository.JournalEntryRepository;
import com.vpm.Accounts.Repository.PurchaseRepository;
import com.vpm.Accounts.Repository.SaleRepository;
import com.vpm.Accounts.Repository.GST.CreditDebitNoteRepository;
import com.vpm.Accounts.Repository.GST.EInvoiceRecordRepository;
import com.vpm.Accounts.Repository.GST.EWayBillRecordRepository;
import com.vpm.Accounts.Repository.GST.GSTRegistrationRepository;
import com.vpm.Accounts.Repository.GST.TaxInvoiceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InvoiceDocumentServiceTest {
    private final SaleRepository sales = mock(SaleRepository.class);
    private final PurchaseRepository purchases = mock(PurchaseRepository.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final JournalEntryRepository journals = mock(JournalEntryRepository.class);
    private final TaxInvoiceRepository taxes = mock(TaxInvoiceRepository.class);
    private final GSTRegistrationRepository registrations = mock(GSTRegistrationRepository.class);
    private final CreditDebitNoteRepository returnNotes = mock(CreditDebitNoteRepository.class);
    private final InvoiceDocumentService service = new InvoiceDocumentService(
            sales, purchases, accounts, journals, taxes, registrations, returnNotes);

    @Test
    void loadsReturnNotesByTaxInvoiceIdRatherThanSaleId() {
        ReflectionTestUtils.setField(service, "eInvoices", mock(EInvoiceRecordRepository.class));
        ReflectionTestUtils.setField(service, "eWayBills", mock(EWayBillRecordRepository.class));

        Sale sale = new Sale();
        sale.setVoucherNumber("SV-1-2026-000001");
        sale.setCustomerName("ram");
        when(sales.findById(1L)).thenReturn(Optional.of(sale));

        TaxInvoice taxInvoice = new TaxInvoice();
        taxInvoice.setSourceType("SALE");
        taxInvoice.setSourceId(1L);
        taxInvoice.setCustomerName("ram");
        ReflectionTestUtils.setField(taxInvoice, "id", 91L);
        when(taxes.findBySourceTypeAndSourceId("SALE", 1L))
                .thenReturn(Optional.of(taxInvoice));

        CreditDebitNote returnNote = new CreditDebitNote();
        returnNote.setId(4L);
        returnNote.setNoteNumber("4");
        returnNote.setTransactionType("SALES");
        returnNote.setStatus(InvoiceStatus.CONFIRMED);
        returnNote.setTotal(new BigDecimal("2000.00"));
        when(returnNotes.findByOriginalInvoiceId(91L)).thenReturn(List.of(returnNote));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> returnedNotes =
                (List<Map<String, Object>>) service.document("SALE", 1L).get("returns");

        assertEquals(1, returnedNotes.size());
        assertEquals(new BigDecimal("2000.00"), returnedNotes.get(0).get("total"));
        verify(returnNotes).findByOriginalInvoiceId(91L);
    }
}
