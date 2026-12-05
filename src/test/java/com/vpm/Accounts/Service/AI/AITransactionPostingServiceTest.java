package com.vpm.Accounts.Service.AI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.vpm.Accounts.DTO.AI.AITransactionDraftDTO;
import com.vpm.Accounts.DTO.AI.AITransactionItemDTO;
import com.vpm.Accounts.Entity.Account;
import com.vpm.Accounts.Entity.Product;
import com.vpm.Accounts.Entity.Purchase;
import com.vpm.Accounts.Repository.AccountRepository;
import com.vpm.Accounts.Repository.ProductRepository;
import com.vpm.Accounts.Service.PurchaseService;

class AITransactionPostingServiceTest {

    private final AITransactionPostingService validationService =
            new AITransactionPostingService(null, null, null, null, null);

    @Test
    void rejectsUnsupportedTransactionTypeBeforePosting() {
        AITransactionDraftDTO draft = validDraft();
        draft.setTransactionType("JOURNAL");

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> validationService.post(draft));

        assertEquals("Transaction type must be PURCHASE or SALES", exception.getMessage());
    }

    @Test
    void rejectsFractionalQuantityBeforePosting() {
        AITransactionDraftDTO draft = validDraft();
        draft.getItems().get(0).setQuantity(new BigDecimal("1.5"));

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> validationService.post(draft));

        assertEquals(
                "Fractional quantities are not supported for Test product",
                exception.getMessage());
    }

    @Test
    void allowsMissingInvoiceTotalAndUsesCalculatedTransactionTotal() {
        AITransactionDraftDTO draft = validDraft();
        draft.setInvoiceTotal(null);

        AccountRepository accountRepository = mock(AccountRepository.class);
        ProductRepository productRepository = mock(ProductRepository.class);
        PurchaseService purchaseService = mock(PurchaseService.class);
        Product product = new Product();
        product.setId(1L);
        product.setName("Test product");
        product.setActive(true);
        product.setGstRate(new BigDecimal("18"));
        product.setCessRate(new BigDecimal("1"));
        product.setHsnSacCode("490199");
        draft.getItems().get(0).setProductId(1L);
        draft.getItems().get(0).setGstRate(new BigDecimal("18"));
        draft.getItems().get(0).setCessRate(new BigDecimal("1"));
        draft.getItems().get(0).setHsnSacCode("490199");
        when(accountRepository.findFirstByNameIgnoreCase("Test supplier"))
                .thenReturn(Optional.of(new Account()));
        when(productRepository.findById(1L)).thenReturn(Optional.of(product));
        Purchase savedPurchase = new Purchase();
        savedPurchase.setGrandTotal(new BigDecimal("118.00"));
        when(purchaseService.savePurchase(any(Purchase.class))).thenReturn(savedPurchase);
        AITransactionPostingService service = new AITransactionPostingService(
                accountRepository,
                productRepository,
                null,
                purchaseService,
                null);

        assertDoesNotThrow(() -> service.post(draft));
        var purchaseCaptor = org.mockito.ArgumentCaptor.forClass(Purchase.class);
        verify(purchaseService).savePurchase(purchaseCaptor.capture());
        Product postedProduct = purchaseCaptor.getValue().getItems().get(0).getProduct();
        assertEquals(new BigDecimal("18"), postedProduct.getGstRate());
        assertEquals(new BigDecimal("1"), postedProduct.getCessRate());
        assertEquals("490199", postedProduct.getHsnSacCode());
    }

    @Test
    void rejectsEmptyTransactionBatch() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> validationService.postBatch(List.of()));

        assertEquals("At least one transaction is required", exception.getMessage());
    }

    @Test
    void appliesInvoiceHsnToExistingProductWhenCatalogCodeIsMissing() {
        AITransactionItemDTO item = new AITransactionItemDTO();
        item.setProductName("Test product");
        item.setHsnSacCode("490199");
        Product product = new Product();
        product.setName("Test product");

        boolean updated = validationService.applyInvoiceHsnIfProvided(item, product);

        assertTrue(updated);
        assertEquals("490199", product.getHsnSacCode());
    }

    @Test
    void rejectsInvalidInvoiceHsnBeforePosting() {
        AITransactionItemDTO item = new AITransactionItemDTO();
        item.setProductName("Test product");
        item.setHsnSacCode("BOOKS");
        Product product = new Product();
        product.setName("Test product");

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> validationService.applyInvoiceHsnIfProvided(item, product));

        assertEquals("HSN/SAC code for \"Test product\" must contain 4 to 8 digits.", exception.getMessage());
    }

    private AITransactionDraftDTO validDraft() {
        AITransactionDraftDTO draft = new AITransactionDraftDTO();
        draft.setTransactionType("PURCHASE");
        draft.setDate(LocalDate.of(2026, 10, 14));
        draft.setCounterpartyName("Test supplier");
        draft.setInvoiceTotal(new BigDecimal("100.00"));

        AITransactionItemDTO item = new AITransactionItemDTO();
        item.setProductName("Test product");
        item.setQuantity(BigDecimal.ONE);
        item.setUnitPrice(new BigDecimal("100.00"));
        draft.setItems(List.of(item));
        return draft;
    }
}
