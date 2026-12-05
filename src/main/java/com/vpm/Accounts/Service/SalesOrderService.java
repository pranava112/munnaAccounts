package com.vpm.Accounts.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vpm.Accounts.Entity.Product;
import com.vpm.Accounts.Entity.Sale;
import com.vpm.Accounts.Entity.SaleItem;
import com.vpm.Accounts.Entity.SalesOrder;
import com.vpm.Accounts.Entity.SalesOrderItem;
import com.vpm.Accounts.Repository.ProductRepository;
import com.vpm.Accounts.Repository.SalesOrderItemRepository;
import com.vpm.Accounts.Repository.SalesOrderRepository;
import com.vpm.Accounts.security.TenantContext;

@Service
public class SalesOrderService {
    private final SalesOrderRepository repository;
    private final ProductRepository productRepository;
    private final SaleService saleService;
    private final SalesOrderItemRepository itemRepository;

    public SalesOrderService(SalesOrderRepository repository, ProductRepository productRepository,
                             SaleService saleService, SalesOrderItemRepository itemRepository) {
        this.repository = repository;
        this.productRepository = productRepository;
        this.saleService = saleService;
        this.itemRepository = itemRepository;
    }

    public List<SalesOrder> findAll() {
        return repository.findAll();
    }

    public SalesOrder findById( Long id) {
        return repository.findById(id).orElseThrow(() -> new IllegalArgumentException("Sales order not found"));
    }

    @Transactional
    public SalesOrder create(SalesOrder input) {
        normalizeAndValidate(input);
        input.setStatus("DRAFT");
        input.setOrderNumber("SO-" + TenantContext.require() + "-"
                + LocalDate.now().getYear() + "-" + System.nanoTime());
        input.setConvertedVoucherNumber(null);
        input.setConvertedTransactionId(null);
        SalesOrder saved = repository.saveAndFlush(input);
        saved.setOrderNumber(generateNumber("SO", saved.getId()));
        repository.saveAndFlush(saved);
        persistSalesOrderLines(saved);
        return salesOrderRepositoryReload(saved);
    }

    @Transactional
    public SalesOrder update(Long id, SalesOrder input) {
        SalesOrder existing = findById(id);
        if (!"DRAFT".equals(existing.getStatus())) {
            throw new IllegalArgumentException("Only draft sales orders can be edited");
        }
        normalizeAndValidate(input);
        existing.setCustomerName(input.getCustomerName().trim());
        existing.setPhoneNumber(input.getPhoneNumber());
        existing.setOrderDate(input.getOrderDate());
        existing.setExpectedDate(input.getExpectedDate());
        existing.setDescription(input.getDescription());
        existing.setItems(input.getItems());
        existing.setTotalAmount(calculateTotal(existing));
        repository.saveAndFlush(existing);
        persistSalesOrderLines(existing);
        return salesOrderRepositoryReload(existing);
    }

    @Transactional
    public SalesOrder confirm(Long id) {
        SalesOrder order = findById(id);
        if (!"DRAFT".equals(order.getStatus())) {
            throw new IllegalArgumentException("Only draft sales orders can be confirmed");
        }
        order.setStatus("CONFIRMED");
        return repository.save(order);
    }

    @Transactional
    public SalesOrder cancel(Long id, String reason) {
        SalesOrder order = findById(id);
        if ("FULFILLED".equals(order.getStatus()) || "CANCELLED".equals(order.getStatus())) {
            throw new IllegalArgumentException("This sales order cannot be cancelled");
        }
        if (reason == null || reason.trim().isEmpty()) {
            throw new IllegalArgumentException("Cancellation reason is required");
        }
        order.setStatus("CANCELLED");
        order.setCancellationReason(reason.trim());
        return repository.save(order);
    }

    @Transactional
    public SalesOrder fulfill(Long id, String voucherNumber, Long transactionId) {
        SalesOrder order = findById(id);
        if (!"CONFIRMED".equals(order.getStatus())) {
            throw new IllegalArgumentException("Only confirmed sales orders can be fulfilled");
        }
        if (voucherNumber == null || voucherNumber.isBlank() || transactionId == null) {
            throw new IllegalArgumentException("Sales transaction details are required");
        }
        order.setStatus("FULFILLED");
        order.setConvertedVoucherNumber(voucherNumber.trim());
        order.setConvertedTransactionId(transactionId);
        return repository.save(order);
    }

    @Transactional
    public SalesOrder convertToSale(Long id) {
        SalesOrder order = findById(id);
        if (!"CONFIRMED".equals(order.getStatus())) {
            throw new IllegalArgumentException("Only confirmed sales orders can be converted");
        }

        Sale sale = new Sale();
        sale.setCustomerName(order.getCustomerName());
        sale.setDate(LocalDate.now());
        sale.setDescription("Converted from sales order " + order.getOrderNumber()
                + (order.getDescription() == null ? "" : " - " + order.getDescription()));
        sale.setCashPaid(BigDecimal.ZERO);
        sale.setSubtotal(order.getTotalAmount());
        sale.setNetAmount(order.getTotalAmount());
        sale.setGstTaxableAmount(order.getTotalAmount());
        sale.setGstCgst(BigDecimal.ZERO);
        sale.setGstSgst(BigDecimal.ZERO);
        sale.setGstIgst(BigDecimal.ZERO);
        sale.setGstCess(BigDecimal.ZERO);
        sale.setGstTotal(BigDecimal.ZERO);
        sale.setGrandTotal(order.getTotalAmount());

        List<SaleItem> saleItems = new ArrayList<>();
        for (SalesOrderItem line : order.getItems()) {
            if (line.getQuantity() <= 0) throw new IllegalArgumentException("Order quantities must be greater than zero");
            SaleItem saleItem = new SaleItem();
            saleItem.setProduct(productRepository.findById(line.getProduct().getId())
                    .orElseThrow(() -> new IllegalArgumentException("Order product not found")));
            saleItem.setQuantity(line.getQuantity());
            saleItem.setPrice(line.getUnitPrice());
            saleItems.add(saleItem);
        }
        sale.setItems(saleItems);
        Sale savedSale = saleService.saveSale(sale);

        order.setStatus("FULFILLED");
        order.setConvertedTransactionId(savedSale.getId());
        order.setConvertedVoucherNumber(savedSale.getVoucherNumber());
        return repository.save(order);
    }

    private void normalizeAndValidate(SalesOrder input) {
        if (input == null || input.getCustomerName() == null || input.getCustomerName().isBlank()) {
            throw new IllegalArgumentException("Customer name is required");
        }
        input.setPhoneNumber(normalizePhone(input.getPhoneNumber()));
        if (input.getOrderDate() == null) input.setOrderDate(LocalDate.now());
        if (input.getExpectedDate() != null && input.getExpectedDate().isBefore(input.getOrderDate())) {
            throw new IllegalArgumentException("Expected date cannot be before the order date");
        }
        if (input.getItems() == null || input.getItems().isEmpty()) {
            throw new IllegalArgumentException("At least one order line is required");
        }
        for (SalesOrderItem line : input.getItems()) {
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

    private BigDecimal calculateTotal(SalesOrder order) {
        return order.getItems().stream()
                .map(SalesOrderItem::getTotal)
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

    private void persistSalesOrderLines(SalesOrder order) {
        if (order.getItems() == null) return;
        for (SalesOrderItem line : order.getItems()) {
            line.setSalesOrder(order);
            itemRepository.saveAndFlush(line);
        }
    }

    private SalesOrder salesOrderRepositoryReload(SalesOrder order) {
        return repository.findById(order.getId())
                .orElseThrow(() -> new IllegalArgumentException("Sales order not found"));
    }
}
