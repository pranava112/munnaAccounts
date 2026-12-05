package com.vpm.Accounts.Service.AI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.vpm.Accounts.DTO.AI.AIAccountDTO;
import com.vpm.Accounts.DTO.AI.AIProductDTO;
import com.vpm.Accounts.DTO.AI.AITransactionDraftDTO;

class AITransactionTextParserTest {

    private final AITransactionTextParser parser = new AITransactionTextParser();
    private final LocalDate date = LocalDate.of(2026, 10, 16);
    private final List<AIAccountDTO> accounts = List.of(
            new AIAccountDTO(7L, "Sai", "SUP-001", "CREDITORS", "Sundry Creditors"));
    private final List<AIProductDTO> products = List.of(
            new AIProductDTO(
                    15L,
                    "Telugu Book",
                    new BigDecimal("40.00"),
                    new BigDecimal("60.00"),
                    new BigDecimal("5"),
                    BigDecimal.ZERO,
                    "490199",
                    BigDecimal.TEN));

    @Test
    void parsesPurchaseTextWithoutCallingAnAiProviderAndCopiesProductTaxDetails() {
        AITransactionDraftDTO draft = parser.parse(
                "purchase of Telugu books of 15 from sai",
                date,
                accounts,
                products);

        assertEquals("PURCHASE", draft.getTransactionType());
        assertEquals(date, draft.getDate());
        assertEquals("Sai", draft.getCounterpartyName());
        assertNull(draft.getInvoiceTotal());
        assertEquals(15L, draft.getItems().get(0).getProductId());
        assertEquals("Telugu Book", draft.getItems().get(0).getProductName());
        assertEquals(new BigDecimal("15"), draft.getItems().get(0).getQuantity());
        assertEquals(new BigDecimal("40.00"), draft.getItems().get(0).getUnitPrice());
        assertEquals(new BigDecimal("5"), draft.getItems().get(0).getGstRate());
        assertEquals(BigDecimal.ZERO, draft.getItems().get(0).getCessRate());
        assertEquals("490199", draft.getItems().get(0).getHsnSacCode());
        assertEquals(
                "purchase of Telugu books of 15 from sai",
                draft.getDescription());
    }

    @Test
    void parsesMultipleProductsFromOneTextDescription() {
        List<AIProductDTO> catalog = List.of(
                products.get(0),
                new AIProductDTO(
                        16L,
                        "Hindi Book",
                        new BigDecimal("50.00"),
                        new BigDecimal("70.00"),
                        new BigDecimal("12"),
                        BigDecimal.ZERO,
                        "490199",
                        BigDecimal.TEN));
        AITransactionDraftDTO draft = parser.parse(
                "purchase of Telugu books of 15 and 10 Hindi books from Sai",
                date,
                accounts,
                catalog);

        assertEquals(2, draft.getItems().size());
        assertEquals("Telugu Book", draft.getItems().get(0).getProductName());
        assertEquals(new BigDecimal("15"), draft.getItems().get(0).getQuantity());
        assertEquals("Hindi Book", draft.getItems().get(1).getProductName());
        assertEquals(new BigDecimal("10"), draft.getItems().get(1).getQuantity());
        assertEquals(new BigDecimal("50.00"), draft.getItems().get(1).getUnitPrice());
    }

    @Test
    void parsesSalesQuantityBeforeItemNameAndUsesCatalogueSellingPrice() {
        AITransactionDraftDTO draft = parser.parse(
                "sale 2 Telugu books to Lakshmi",
                date,
                List.of(new AIAccountDTO(8L, "Lakshmi", "CUS-001", "DEBTORS", "Sundry Debtors")),
                products);

        assertEquals("SALES", draft.getTransactionType());
        assertEquals(new BigDecimal("2"), draft.getItems().get(0).getQuantity());
        assertEquals(new BigDecimal("60.00"), draft.getItems().get(0).getUnitPrice());
    }

    @Test
    void leavesPriceBlankAndWarnsWhenNoProductMatches() {
        AITransactionDraftDTO draft = parser.parse(
                "purchase of Telugu books of 15 from Sai",
                date,
                accounts,
                List.of());

        assertNull(draft.getItems().get(0).getProductId());
        assertNull(draft.getItems().get(0).getUnitPrice());
        assertEquals(2, draft.getWarnings().size());
    }

    @Test
    void parsesPaymentReceiptContraAndJournalVoucherTextIntoBalancedDrafts() {
        List<AIAccountDTO> ledgers = List.of(
                new AIAccountDTO(7L, "Sai", "SUP-001", "CREDITORS", "Sundry Creditors"),
                new AIAccountDTO(9L, "Cash", "CASH-001", "ASSET", "Cash-in-Hand"),
                new AIAccountDTO(10L, "Bank", "BANK-001", "ASSET", "Bank Accounts"),
                new AIAccountDTO(11L, "Rent", "EXP-001", "EXPENSE", "Indirect Expenses"));

        var payment = assertInstanceOf(
                com.vpm.Accounts.DTO.AI.AIJournalDraftDTO.class,
                parser.parseEntry("payment of 5,000 to Sai from Cash", date, ledgers, products));
        assertEquals("PAYMENT", payment.getVoucherType());
        assertEquals("payment of 5,000 to Sai from Cash", payment.getNarration());
        assertEquals(new BigDecimal("5000"), payment.getLines().get(0).getDebit());
        assertEquals(new BigDecimal("5000"), payment.getLines().get(1).getCredit());

        var receipt = assertInstanceOf(
                com.vpm.Accounts.DTO.AI.AIJournalDraftDTO.class,
                parser.parseEntry("receipt of 1200 from Sai into Bank", date, ledgers, products));
        assertEquals("RECEIPT", receipt.getVoucherType());
        assertEquals("Bank", receipt.getLines().get(0).getAccountName());

        var contra = assertInstanceOf(
                com.vpm.Accounts.DTO.AI.AIJournalDraftDTO.class,
                parser.parseEntry("contra transfer of 1000 from Bank to Cash", date, ledgers, products));
        assertEquals("CONTRA", contra.getVoucherType());
        assertEquals("Cash", contra.getLines().get(0).getAccountName());

        var journal = assertInstanceOf(
                com.vpm.Accounts.DTO.AI.AIJournalDraftDTO.class,
                parser.parseEntry("journal debit Rent 2000 credit Cash 2000", date, ledgers, products));
        assertEquals("JOURNAL", journal.getVoucherType());
        assertEquals(new BigDecimal("2000"), journal.getLines().get(0).getDebit());
    }

    @Test
    void rejectsUnbalancedJournalVoucherText() {
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> parser.parseEntry(
                        "journal debit Rent 2000 credit Cash 1500",
                        date,
                        accounts,
                        products));
    }
}
