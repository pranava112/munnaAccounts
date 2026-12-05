package com.vpm.Accounts;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vpm.Accounts.Entity.Product;
import com.vpm.Accounts.Entity.Warehouse;
import com.vpm.Accounts.Repository.ProductRepository;
import com.vpm.Accounts.Service.Inventory.InventoryLedgerService;
import com.vpm.Accounts.security.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class InventoryLedgerResponseTest {
    private static final Long TENANT_ID = 987654321L;

    @Autowired
    private InventoryLedgerService inventoryLedgerService;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    void ledgerAndBalancesSerializeLazyEntityReferencesInsideServiceTransaction() throws Exception {
        TenantContext.set(TENANT_ID);
        Product product = new Product();
        product.setName("Inventory Ledger Serialization Test");
        product.setCurrentStockQuantity(new BigDecimal("4"));
        product.setCostPrice(new BigDecimal("12"));
        productRepository.save(product);

        inventoryLedgerService.warehouses();
        String ledgerJson = objectMapper.writeValueAsString(inventoryLedgerService.ledger(null, null));
        String balancesJson = objectMapper.writeValueAsString(inventoryLedgerService.stocks(null));
        Warehouse mainWarehouse = inventoryLedgerService.warehouses().get(0);
        Warehouse secondWarehouse = inventoryLedgerService.createWarehouse(
                "Inventory Ledger Test Warehouse", "TEST-LEDGER", null);
        String transferJson = objectMapper.writeValueAsString(inventoryLedgerService.transfer(
                product.getId(), mainWarehouse.getId(), secondWarehouse.getId(),
                BigDecimal.ONE, "TEST-TRANSFER", "test transfer"));

        assertTrue(ledgerJson.contains("Inventory Ledger Serialization Test"));
        assertTrue(balancesJson.contains("Inventory Ledger Serialization Test"));
        assertTrue(balancesJson.contains("Main Warehouse"));
        assertTrue(transferJson.contains("TRANSFER_OUT"));
        assertTrue(transferJson.contains("TRANSFER_IN"));
    }
}
