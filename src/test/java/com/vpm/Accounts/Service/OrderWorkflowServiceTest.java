package com.vpm.Accounts.Service;

import com.vpm.Accounts.Entity.Product;
import com.vpm.Accounts.Entity.PurchaseOrder;
import com.vpm.Accounts.Entity.PurchaseOrderItem;
import com.vpm.Accounts.Entity.SalesOrder;
import com.vpm.Accounts.Entity.SalesOrderItem;
import com.vpm.Accounts.Repository.ProductRepository;
import com.vpm.Accounts.Repository.PurchaseOrderRepository;
import com.vpm.Accounts.Repository.SalesOrderRepository;
import com.vpm.Accounts.security.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest
class OrderWorkflowServiceTest {
    private static final Long TENANT_ID = 99101L;

    @Autowired SalesOrderService salesOrderService;
    @Autowired PurchaseOrderService purchaseOrderService;
    @Autowired SalesOrderRepository salesOrderRepository;
    @Autowired PurchaseOrderRepository purchaseOrderRepository;
    @Autowired ProductRepository productRepository;

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    void createSalesOrderPersistsProductLine() {
        TenantContext.set(TENANT_ID);
        Product product = product("Sales test product", "100");

        SalesOrder input = new SalesOrder();
        input.setCustomerName("Test customer");
        input.setPhoneNumber("8888888888");
        input.setOrderDate(LocalDate.now());
        SalesOrderItem line = new SalesOrderItem();
        line.setProductId(product.getId());
        line.setQuantity(3);
        line.setUnitPrice(new BigDecimal("100"));
        input.setItems(java.util.List.of(line));
        assertEquals(1, input.getItems().size());

        SalesOrder saved = salesOrderService.create(input);
        assertEquals(1, saved.getItems().size());
        SalesOrder reloaded = salesOrderRepository.findById(saved.getId()).orElseThrow();

        assertEquals(1, reloaded.getItems().size());
        assertEquals(product.getId(), reloaded.getItems().get(0).getProduct().getId());
        assertEquals(3, reloaded.getItems().get(0).getQuantity());
    }

    @Test
    void createPurchaseOrderPersistsProductLine() {
        TenantContext.set(TENANT_ID);
        Product product = product("Purchase test product", "80");

        PurchaseOrder input = new PurchaseOrder();
        input.setSupplierName("Test supplier");
        input.setPhoneNumber("9999999999");
        input.setOrderDate(LocalDate.now());
        PurchaseOrderItem line = new PurchaseOrderItem();
        line.setProductId(product.getId());
        line.setQuantity(4);
        line.setUnitPrice(new BigDecimal("80"));
        input.setItems(java.util.List.of(line));
        assertEquals(1, input.getItems().size());

        PurchaseOrder saved = purchaseOrderService.create(input);
        assertEquals(1, saved.getItems().size());
        PurchaseOrder reloaded = purchaseOrderRepository.findById(saved.getId()).orElseThrow();

        assertEquals(1, reloaded.getItems().size());
        assertEquals(product.getId(), reloaded.getItems().get(0).getProduct().getId());
        assertEquals(4, reloaded.getItems().get(0).getQuantity());
        assertNotNull(reloaded.getItems().get(0).getProduct().getName());
    }

    private Product product(String name, String price) {
        Product product = new Product();
        product.setName(name);
        product.setSellingPrice(new BigDecimal(price));
        product.setPurchasePrice(new BigDecimal(price));
        return productRepository.save(product);
    }
}