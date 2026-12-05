package com.vpm.Accounts;

import com.vpm.Accounts.DTO.Inventory.InventoryReportResponse;
import com.vpm.Accounts.Entity.Product;
import com.vpm.Accounts.Entity.Purchase;
import com.vpm.Accounts.Entity.Sale;
import com.vpm.Accounts.Entity.SaleItem;
import com.vpm.Accounts.Repository.ProductRepository;
import com.vpm.Accounts.Repository.PurchaseRepository;
import com.vpm.Accounts.Repository.SaleRepository;
import com.vpm.Accounts.Service.Inventory.InventoryReportService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InventoryReportAccuracyTest {

    @Test
    void stockDetailsReconcilesToPersistedCurrentStock() {
        Product product = product(1L, "Book", "45", "5");
        product.setOpeningStockQuantity(new BigDecimal("55"));

        Sale sale = new Sale();
        sale.setDate(LocalDate.of(2026, 5, 1));
        SaleItem saleItem = new SaleItem();
        saleItem.setProduct(product);
        saleItem.setQuantity(56);
        sale.setItems(List.of(saleItem));

        Purchase purchase = new Purchase();
        purchase.setDate(LocalDate.of(2026, 5, 1));
        com.vpm.Accounts.Entity.PurchaseItem purchaseItem =
                new com.vpm.Accounts.Entity.PurchaseItem();
        purchaseItem.setProduct(product);
        purchaseItem.setQuantity(51);
        purchase.setItems(List.of(purchaseItem));

        InventoryReportService service = service(List.of(product), List.of(sale), List.of(purchase));
        InventoryReportResponse report = service.stockDetails(
                LocalDate.of(2026, 4, 1), LocalDate.of(2027, 3, 31));

        Map<String, Object> row = report.getRows().get(0);
        assertEquals(new BigDecimal("10"), row.get("openingQuantity"));
        assertEquals(new BigDecimal("5"), row.get("closingQuantity"));
        assertEquals(new BigDecimal("5"), report.getTotalQuantity());
    }

    @Test
    void itemProfitLossIncludesProductsWithoutSalesAndCalculatesTotals() {
        Product soldProduct = product(1L, "Sold book", "4", "3");
        Product unsoldProduct = product(2L, "Unsold book", "8", "8");

        Sale sale = new Sale();
        sale.setDate(LocalDate.of(2026, 5, 1));
        sale.setDiscountAmount(new BigDecimal("2"));
        SaleItem item = new SaleItem();
        item.setProduct(soldProduct);
        item.setQuantity(2);
        item.setPrice(new BigDecimal("10"));
        item.setCostPriceAtSale(new BigDecimal("4"));
        sale.setItems(List.of(item));

        InventoryReportService service = service(
                List.of(soldProduct, unsoldProduct), List.of(sale), List.of());
        InventoryReportResponse report = service.itemProfitLoss(
                LocalDate.of(2026, 4, 1), LocalDate.of(2027, 3, 31));

        assertEquals(2, report.getRows().size());
        assertEquals(BigDecimal.ZERO, report.getRows().get(1).get("quantitySold"));
        assertEquals(new BigDecimal("18.00"), report.getTotalSales());
        assertEquals(new BigDecimal("2.00"), report.getTotalDiscount());
        assertEquals(new BigDecimal("8.00"), report.getTotalCost());
        assertEquals(new BigDecimal("10.00"), report.getTotalProfit());
    }

    @Test
    void categoryAndPartyReportsExposeTheirOwnTransactionTotals() {
        Product product = product(1L, "Book", "4", "3");

        Sale sale = new Sale();
        sale.setDate(LocalDate.of(2026, 5, 1));
        sale.setCustomerName("Customer");
        sale.setDiscountAmount(new BigDecimal("2"));
        SaleItem saleItem = new SaleItem();
        saleItem.setProduct(product);
        saleItem.setQuantity(2);
        saleItem.setPrice(new BigDecimal("10"));
        sale.setItems(List.of(saleItem));

        Purchase purchase = new Purchase();
        purchase.setDate(LocalDate.of(2026, 5, 2));
        purchase.setSupplierName("Supplier");
        com.vpm.Accounts.Entity.PurchaseItem purchaseItem =
                new com.vpm.Accounts.Entity.PurchaseItem();
        purchaseItem.setProduct(product);
        purchaseItem.setQuantity(3);
        purchaseItem.setPrice(new BigDecimal("4"));
        purchase.setItems(List.of(purchaseItem));

        InventoryReportService service = service(List.of(product), List.of(sale), List.of(purchase));
        LocalDate from = LocalDate.of(2026, 4, 1);
        LocalDate to = LocalDate.of(2027, 3, 31);

        InventoryReportResponse salesByCategory = service.salesByCategory(from, to);
        assertEquals(new BigDecimal("2"), salesByCategory.getTotalQuantity());
        assertEquals(new BigDecimal("18.00"), salesByCategory.getTotalSales());
        assertEquals(new BigDecimal("2.00"), salesByCategory.getTotalDiscount());

        InventoryReportResponse purchasesByCategory = service.purchasesByCategory(from, to);
        assertEquals(new BigDecimal("3"), purchasesByCategory.getTotalQuantity());
        assertEquals(new BigDecimal("12.00"), purchasesByCategory.getTotalPurchases());

        InventoryReportResponse partyReport = service.itemParty(from, to);
        assertEquals(new BigDecimal("5"), partyReport.getTotalQuantity());
        assertEquals(new BigDecimal("18.00"), partyReport.getTotalSales());
        assertEquals(new BigDecimal("12.00"), partyReport.getTotalPurchases());
    }

    private InventoryReportService service(
            List<Product> products, List<Sale> sales, List<Purchase> purchases) {
        ProductRepository productRepository = mock(ProductRepository.class);
        SaleRepository saleRepository = mock(SaleRepository.class);
        PurchaseRepository purchaseRepository = mock(PurchaseRepository.class);
        when(productRepository.findAll()).thenReturn(products);
        when(saleRepository.findAll()).thenReturn(sales);
        when(purchaseRepository.findAll()).thenReturn(purchases);
        return new InventoryReportService(productRepository, saleRepository, purchaseRepository);
    }

    private Product product(Long id, String name, String cost, String currentQuantity) {
        Product product = new Product();
        product.setId(id);
        product.setName(name);
        product.setCategory("Books");
        product.setCostPrice(new BigDecimal(cost));
        product.setPurchasePrice(new BigDecimal(cost));
        product.setCurrentStockQuantity(new BigDecimal(currentQuantity));
        return product;
    }
}
