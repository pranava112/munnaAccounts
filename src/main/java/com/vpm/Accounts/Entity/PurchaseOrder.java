package com.vpm.Accounts.Entity;

import com.fasterxml.jackson.annotation.JsonManagedReference;
import com.vpm.Accounts.security.TenantEntityListener;
import jakarta.persistence.*;
import org.hibernate.annotations.TenantId;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "purchase_orders", uniqueConstraints = @UniqueConstraint(
        name = "uk_purchase_order_tenant_number",
        columnNames = {"tenant_id", "order_number"}))
@EntityListeners(TenantEntityListener.class)
public class PurchaseOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_number", nullable = false)
    private String orderNumber;
    @Column(name = "supplier_name", nullable = false)
    private String supplierName;
    @Column(name = "phone_number", length = 40)
    private String phoneNumber;
    @Column(nullable = false)
    private LocalDate orderDate;
    private LocalDate expectedDate;
    @Column(length = 2000)
    private String description;
    @Column(nullable = false, length = 30)
    private String status = "DRAFT";
    @Column(name = "cancellation_reason", length = 1000)
    private String cancellationReason;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal totalAmount = BigDecimal.ZERO;
    private String convertedVoucherNumber;
    private Long convertedTransactionId;

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private Long tenantId;

    @OneToMany(mappedBy = "purchaseOrder", cascade = CascadeType.ALL, orphanRemoval = true,
            fetch = FetchType.EAGER)
    @JsonManagedReference
    private List<PurchaseOrderItem> items = new ArrayList<>();

    public void setItems(List<PurchaseOrderItem> items) {
        this.items.clear();
        if (items != null) {
            for (PurchaseOrderItem item : new ArrayList<>(items)) {
                if (item != null) {
                    item.setPurchaseOrder(this);
                    this.items.add(item);
                }
            }
        }
    }

    public Long getId() { return id; }
    public String getOrderNumber() { return orderNumber; }
    public void setOrderNumber(String orderNumber) { this.orderNumber = orderNumber; }
    public String getSupplierName() { return supplierName; }
    public void setSupplierName(String supplierName) { this.supplierName = supplierName; }
    public String getPhoneNumber() { return phoneNumber; }
    public void setPhoneNumber(String phoneNumber) { this.phoneNumber = phoneNumber; }
    public LocalDate getOrderDate() { return orderDate; }
    public void setOrderDate(LocalDate orderDate) { this.orderDate = orderDate; }
    public LocalDate getExpectedDate() { return expectedDate; }
    public void setExpectedDate(LocalDate expectedDate) { this.expectedDate = expectedDate; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getCancellationReason() { return cancellationReason; }
    public void setCancellationReason(String cancellationReason) { this.cancellationReason = cancellationReason; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }
    public String getConvertedVoucherNumber() { return convertedVoucherNumber; }
    public void setConvertedVoucherNumber(String convertedVoucherNumber) { this.convertedVoucherNumber = convertedVoucherNumber; }
    public Long getConvertedTransactionId() { return convertedTransactionId; }
    public void setConvertedTransactionId(Long convertedTransactionId) { this.convertedTransactionId = convertedTransactionId; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public List<PurchaseOrderItem> getItems() { return items; }
}
