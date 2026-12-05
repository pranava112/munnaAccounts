package com.vpm.Accounts.Service;

import com.vpm.Accounts.Entity.*;
import com.vpm.Accounts.Repository.ProductRepository;
import com.vpm.Accounts.Repository.PurchaseOrderItemRepository;
import com.vpm.Accounts.Repository.PurchaseOrderRepository;
import com.vpm.Accounts.security.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Service
public class PurchaseOrderService {
    private final PurchaseOrderRepository repository;
    private final ProductRepository productRepository;
    private final PurchaseService purchaseService;
    private final PurchaseOrderItemRepository itemRepository;

    public PurchaseOrderService(PurchaseOrderRepository repository, ProductRepository productRepository,
                                PurchaseService purchaseService, PurchaseOrderItemRepository itemRepository) {
        this.repository = repository;
        this.productRepository = productRepository;
        this.purchaseService = purchaseService;
        this.itemRepository = itemRepository;
    }

    public List<PurchaseOrder> findAll() {
        return repository.findAll();
    }

    public PurchaseOrder findById(Long id) {
        return repository.findById(id).orElseThrow(() -> new IllegalArgumentException("Purchase order not found"));
    }

    @Transactional
    public PurchaseOrder create(PurchaseOrder input) {
        normalizeAndValidate(input);
        input.setStatus("DRAFT");
        input.setOrderNumber("PO-" + TenantContext.require() + "-"
                + LocalDate.now().getYear() + "-" + System.nanoTime());
        input.setConvertedVoucherNumber(null);
        input.setConvertedTransactionId(null);
        PurchaseOrder saved = repository.saveAndFlush(input);
        saved.setOrderNumber(generateNumber("PO", saved.getId()));
        repository.saveAndFlush(saved);
        persistPurchaseOrderLines(saved);
        return purchaseOrderRepositoryReload(saved);
    }

    @Transactional
    public PurchaseOrder update(Long id, PurchaseOrder input) {
        PurchaseOrder existing = findById(id);
        if (!"DRAFT".equals(existing.getStatus())) {
            throw new IllegalArgumentException("Only draft purchase orders can be edited");
        }
        normalizeAndValidate(input);
        existing.setSupplierName(input.getSupplierName().trim());
        existing.setPhoneNumber(input.getPhoneNumber());
        existing.setOrderDate(input.getOrderDate());
        existing.setExpectedDate(input.getExpectedDate());
        existing.setDescription(input.getDescription());
        existing.setItems(input.getItems());
        existing.setTotalAmount(calculateTotal(existing));
        repository.saveAndFlush(existing);
        persistPurchaseOrderLines(existing);
        return purchaseOrderRepositoryReload(existing);
    }

    @Transactional
    public PurchaseOrder confirm(Long id) {
        PurchaseOrder order = findById(id);
        if (!"DRAFT".equals(order.getStatus())) {
            throw new IllegalArgumentException("Only draft purchase orders can be confirmed");
        }
        order.setStatus("CONFIRMED");
        return repository.save(order);
    }

    @Transactional
    public PurchaseOrder cancel(Long id, String reason) {
        PurchaseOrder order = findById(id);
        if ("FULFILLED".equals(order.getStatus()) || "CANCELLED".equals(order.getStatus())) {
            throw new IllegalArgumentException("This purchase order cannot be cancelled");
        }
        if (reason == null || reason.trim().isEmpty()) {
            throw new IllegalArgumentException("Cancellation reason is required");
        }
        order.setStatus("CANCELLED");
        order.setCancellationReason(reason.trim());
        return repository.save(order);
    }

    @Transactional
    public PurchaseOrder fulfill(Long id, String voucherNumber, Long transactionId) {
        PurchaseOrder order = findById(id);
        if (!"CONFIRMED".equals(order.getStatus())) {
            throw new IllegalArgumentException("Only confirmed purchase orders can be fulfilled");
        }
        if (voucherNumber == null || voucherNumber.isBlank() || transactionId == null) {
            throw new IllegalArgumentException("Purchase transaction details are required");
        }
        order.setStatus("FULFILLED");
        order.setConvertedVoucherNumber(voucherNumber.trim());
        order.setConvertedTransactionId(transactionId);
        return repository.save(order);
    }

    @Transactional
    public PurchaseOrder convertToPurchase(Long id) {
        PurchaseOrder order = findById(id);
        if (!"CONFIRMED".equals(order.getStatus())) {
            throw new IllegalArgumentException("Only confirmed purchase orders can be converted");
        }

        Purchase purchase = new Purchase();
        purchase.setSupplierName(order.getSupplierName());
        purchase.setDate(LocalDate.now());
        purchase.setDescription("Converted from purchase order " + order.getOrderNumber()
                + (order.getDescription() == null ? "" : " - " + order.getDescription()));
        purchase.setCashPaid(BigDecimal.ZERO);
        purchase.setGstTaxableAmount(order.getTotalAmount());
        purchase.setGstCgst(BigDecimal.ZERO);
        purchase.setGstSgst(BigDecimal.ZERO);
        purchase.setGstIgst(BigDecimal.ZERO);
        purchase.setGstCess(BigDecimal.ZERO);
        purchase.setGstTotal(BigDecimal.ZERO);
        purchase.setGrandTotal(order.getTotalAmount());

        List<PurchaseItem> purchaseItems = new ArrayList<>();
        for (PurchaseOrderItem line : order.getItems()) {
            if (line.getQuantity() <= 0) throw new IllegalArgumentException("Order quantities must be greater than zero");
            PurchaseItem purchaseItem = new PurchaseItem();
            purchaseItem.setProduct(productRepository.findById(line.getProduct().getId())
                    .orElseThrow(() -> new IllegalArgumentException("Order product not found")));
            purchaseItem.setQuantity(line.getQuantity());
            purchaseItem.setPrice(line.getUnitPrice());
            purchaseItems.add(purchaseItem);
        }
        purchase.setItems(purchaseItems);
        Purchase savedPurchase = purchaseService.savePurchase(purchase);

        order.setStatus("FULFILLED");
        order.setConvertedTransactionId(savedPurchase.getId());
        order.setConvertedVoucherNumber(savedPurchase.getVoucherNumber());
        return repository.save(order);
    }

    private void normalizeAndValidate(PurchaseOrder input) {
        if (input == null || input.getSupplierName() == null || input.getSupplierName().isBlank()) {
            throw new IllegalArgumentException("Supplier name is required");
        }
        input.setPhoneNumber(normalizePhone(input.getPhoneNumber()));
        if (input.getOrderDate() == null) input.setOrderDate(LocalDate.now());
        if (input.getExpectedDate() != null && input.getExpectedDate().isBefore(input.getOrderDate())) {
            throw new IllegalArgumentException("Expected date cannot be before the order date");
        }
        if (input.getItems() == null || input.getItems().isEmpty()) {
            throw new IllegalArgumentException("At least one order line is required");
        }
        for (PurchaseOrderItem line : input.getItems()) {
            Long productId = line.getProductId();
            if (productId == null && line.getProduct() != null) productId = line.getProduct().getId();
            if (productId == null) {
                throw new IllegalArgumentException("Select a product for every order line");
            }
            Product product = productRepository.findById(productId)
                    .orElseThrow(() -> new IllegalArgumentException("Product not found"));
            line.setProduct(product);
            if (line.getQuantity() <= 0) throw new IllegalArgumentException("Order quantities must be greater than zero");
            if (line.getUnitPrice() == null || line.getUnitPrice().signum() < 0) {
                throw new IllegalArgumentException("Order line price cannot be negative");
            }
        }
        input.setTotalAmount(calculateTotal(input));
    }

    private BigDecimal calculateTotal(PurchaseOrder order) {
        return order.getItems().stream()
                .map(PurchaseOrderItem::getTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private String normalizePhone(String phone) {
        return phone == null ? null : phone.trim();
    }

    private String generateNumber(String prefix, Long id) {
        return String.format("%s-%d-%d-%06d", prefix, TenantContext.require(),
                LocalDate.now().getYear(), id);
    }

    private void persistPurchaseOrderLines(PurchaseOrder order) {
        if (order.getItems() == null) return;
        for (PurchaseOrderItem line : order.getItems()) {
            line.setPurchaseOrder(order);
            itemRepository.saveAndFlush(line);
        }
    }

    private PurchaseOrder purchaseOrderRepositoryReload(PurchaseOrder order) {
        return repository.findById(order.getId())
                .orElseThrow(() -> new IllegalArgumentException("Purchase order not found"));
    }
}
