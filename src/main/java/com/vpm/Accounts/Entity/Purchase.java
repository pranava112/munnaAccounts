package com.vpm.Accounts.Entity;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonManagedReference;

import jakarta.persistence.*;
import org.hibernate.annotations.TenantId;
import com.vpm.Accounts.security.TenantEntityListener;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(
        name = "uk_purchase_tenant_voucher",
        columnNames = {"tenant_id", "voucher_number"}))
@EntityListeners(TenantEntityListener.class)
public class Purchase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(precision = 19, scale = 2)
    private java.math.BigDecimal settledAmount = java.math.BigDecimal.ZERO;
    @Column(precision = 19, scale = 2)
    private java.math.BigDecimal creditAppliedAmount = java.math.BigDecimal.ZERO;
    @Column(length = 4000)
    private String settlementReference;
    @jakarta.persistence.Transient
    @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY)
    private boolean applyAvailableSupplierCredit;

    public java.math.BigDecimal getSettledAmount() { return settledAmount; }
    public void setSettledAmount(java.math.BigDecimal value) { settledAmount = value; }
    public java.math.BigDecimal getCreditAppliedAmount() { return creditAppliedAmount; }
    public void setCreditAppliedAmount(java.math.BigDecimal value) { creditAppliedAmount = value == null ? java.math.BigDecimal.ZERO : value; }
    public String getSettlementReference() { return settlementReference; }
    public void setSettlementReference(String value) { settlementReference = value; }
    public boolean isApplyAvailableSupplierCredit() { return applyAvailableSupplierCredit; }
    public void setApplyAvailableSupplierCredit(boolean value) { applyAvailableSupplierCredit = value; }
    public java.math.BigDecimal getOutstandingAmount() {
        return (grandTotal == null ? java.math.BigDecimal.ZERO : grandTotal)
                .subtract(cashPaid == null ? java.math.BigDecimal.ZERO : cashPaid)
                .subtract(settledAmount == null ? java.math.BigDecimal.ZERO : settledAmount)
                .subtract(creditAppliedAmount == null ? java.math.BigDecimal.ZERO : creditAppliedAmount)
                .max(java.math.BigDecimal.ZERO);
    }
    public String getPaymentStatus() {
        return getOutstandingAmount().signum() == 0 ? "PAID"
                : ((cashPaid == null ? java.math.BigDecimal.ZERO : cashPaid)
                    .add(settledAmount == null ? java.math.BigDecimal.ZERO : settledAmount)
                    .add(creditAppliedAmount == null ? java.math.BigDecimal.ZERO : creditAppliedAmount)
                    .signum() > 0 ? "PARTIAL" : "UNPAID");
    }

    private String supplierName;

    private LocalDate date;

    @Column(length = 2000)
    private String description;

    private Long phoneNo;

    @Column(precision = 19, scale = 2)
    private java.math.BigDecimal gstTaxableAmount = java.math.BigDecimal.ZERO;

    @Column(precision = 19, scale = 2)
    private java.math.BigDecimal gstCgst = java.math.BigDecimal.ZERO;

    @Column(precision = 19, scale = 2)
    private java.math.BigDecimal gstSgst = java.math.BigDecimal.ZERO;

    @Column(precision = 19, scale = 2)
    private java.math.BigDecimal gstIgst = java.math.BigDecimal.ZERO;

    @Column(precision = 19, scale = 2)
    private java.math.BigDecimal gstCess = java.math.BigDecimal.ZERO;

    @Column(precision = 19, scale = 2)
    private java.math.BigDecimal gstTotal = java.math.BigDecimal.ZERO;

    @Column(precision = 19, scale = 2)
    private java.math.BigDecimal grandTotal = java.math.BigDecimal.ZERO;

    @Column(precision = 19, scale = 2)
    private java.math.BigDecimal cashPaid = java.math.BigDecimal.ZERO;

    @Column
    private String voucherNumber;

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private Long tenantId;

    @OneToMany(
            mappedBy = "purchase",
            cascade = CascadeType.ALL,
            orphanRemoval = true,
            fetch = FetchType.EAGER
    )
    @JsonManagedReference
    private List<PurchaseItem> items = new ArrayList<>();

    // =========================================
    // ADD ITEM
    // =========================================

    public void addItem(PurchaseItem item) {

        if (item == null) {
            return;
        }

        items.add(item);
        item.setPurchase(this);
    }

    // =========================================
    // SET ITEMS
    // =========================================

    public void setItems(List<PurchaseItem> items) {

        this.items.clear();

        if (items != null) {

            for (PurchaseItem item : items) {

                if (item != null) {
                    this.items.add(item);
                    item.setPurchase(this);
                }
            }
        }
    }

    // =========================================
    // GETTERS & SETTERS
    // =========================================

    public Long getId() {
        return id;
    }

    public String getSupplierName() {
        return supplierName;
    }

    public void setSupplierName(String supplierName) {
        this.supplierName = supplierName;
    }

    public LocalDate getDate() {
        return date;
    }

    public void setDate(LocalDate date) {
        this.date = date;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Long getPhoneNo() {
        return phoneNo;
    }

    public void setPhoneNo(Long phoneNo) {
        this.phoneNo = phoneNo;
    }

    public java.math.BigDecimal getGstTaxableAmount() { return gstTaxableAmount; }
    public void setGstTaxableAmount(java.math.BigDecimal value) { this.gstTaxableAmount = value; }
    public java.math.BigDecimal getGstCgst() { return gstCgst; }
    public void setGstCgst(java.math.BigDecimal value) { this.gstCgst = value; }
    public java.math.BigDecimal getGstSgst() { return gstSgst; }
    public void setGstSgst(java.math.BigDecimal value) { this.gstSgst = value; }
    public java.math.BigDecimal getGstIgst() { return gstIgst; }
    public void setGstIgst(java.math.BigDecimal value) { this.gstIgst = value; }
    public java.math.BigDecimal getGstCess() { return gstCess; }
    public void setGstCess(java.math.BigDecimal value) { this.gstCess = value; }
    public java.math.BigDecimal getGstTotal() { return gstTotal; }
    public void setGstTotal(java.math.BigDecimal value) { this.gstTotal = value; }
    public java.math.BigDecimal getGrandTotal() { return grandTotal; }
    public void setGrandTotal(java.math.BigDecimal value) { this.grandTotal = value; }
    public java.math.BigDecimal getCashPaid() { return cashPaid; }
    public void setCashPaid(java.math.BigDecimal value) { this.cashPaid = value == null ? java.math.BigDecimal.ZERO : value; }

    public String getVoucherNumber() {
        return voucherNumber;
    }

    public void setVoucherNumber(String voucherNumber) {
        this.voucherNumber = voucherNumber;
    }

    public Long getTenantId() {
        return tenantId;
    }

    public void setTenantId(Long tenantId) {
        this.tenantId = tenantId;
    }

    public List<PurchaseItem> getItems() {
        return items;
    }

    @Column(length=100)
    private String supplierInvoiceNumber;
    public String getSupplierInvoiceNumber() { return supplierInvoiceNumber; }
    public void setSupplierInvoiceNumber(String value) { supplierInvoiceNumber = value; }

    
    private Long gstRegistrationId;
    public Long getGstRegistrationId() { return gstRegistrationId; }
    public void setGstRegistrationId(Long value) { gstRegistrationId = value; }
}
