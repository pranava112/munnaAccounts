package com.vpm.Accounts.Entity.GST;


import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.hibernate.annotations.TenantId;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.vpm.Accounts.Enum.InvoiceStatus;
import com.vpm.Accounts.security.TenantEntityListener;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "tax_invoices", uniqueConstraints = {
        @UniqueConstraint(name = "uk_tax_invoice_tenant_number",
                columnNames = {"tenant_id", "invoice_number"}),
        @UniqueConstraint(name = "uk_tax_invoice_source",
                columnNames = {"tenant_id", "source_type", "source_id"})
})
@EntityListeners(TenantEntityListener.class)
public class TaxInvoice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String invoiceNumber;

    @Column(nullable = false)
    private LocalDate invoiceDate;

    private String customerName;

    private String supplierGSTIN;

    private String customerGSTIN;

    private String customerStateCode;

    private String placeOfSupply;

    @Column(name = "transaction_type", nullable = false)
    private String transactionType = "SALES";

    @Column(name = "source_type")
    private String sourceType;

    @Column(name = "source_id")
    private Long sourceId;

    private BigDecimal taxableAmount;

    private BigDecimal cgst;

    private BigDecimal sgst;

    private BigDecimal igst;

    private BigDecimal cess;

    private BigDecimal totalTax;

    private BigDecimal grandTotal;


    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private InvoiceStatus status = InvoiceStatus.DRAFT;

    // @Enumerated(EnumType.STRING)
    // private InvoiceStatus status;

    @OneToMany(
            mappedBy = "invoice",
            cascade = CascadeType.ALL,
            orphanRemoval = true
    )
    private List<TaxInvoiceLine> lines =
            new ArrayList<>();

    @TenantId
    @Column(name = "tenant_id", updatable = false)
    private Long tenantId;

    public Long getId() {
        return id;
    }

    public String getInvoiceNumber() {
        return invoiceNumber;
    }

    public void setInvoiceNumber(String invoiceNumber) {
        this.invoiceNumber = invoiceNumber;
    }

    public LocalDate getInvoiceDate() {
        return invoiceDate;
    }

    public void setInvoiceDate(LocalDate invoiceDate) {
        this.invoiceDate = invoiceDate;
    }

    public String getCustomerName() {
        return customerName;
    }

    public void setCustomerName(String customerName) {
        this.customerName = customerName;
    }

    public String getCustomerGSTIN() {
        return customerGSTIN;
    }

    public void setCustomerGSTIN(String customerGSTIN) {
        this.customerGSTIN = customerGSTIN;
    }

    public String getSupplierGSTIN() {
        return supplierGSTIN;
    }

    public void setSupplierGSTIN(String supplierGSTIN) {
        this.supplierGSTIN = supplierGSTIN;
    }

    public String getCustomerStateCode() {
        return customerStateCode;
    }

    public void setCustomerStateCode(String customerStateCode) {
        this.customerStateCode = customerStateCode;
    }

    public String getPlaceOfSupply() {
        return placeOfSupply;
    }

    public void setPlaceOfSupply(String placeOfSupply) {
        this.placeOfSupply = placeOfSupply;
    }

    public String getTransactionType() {
        return transactionType;
    }

    public void setTransactionType(String transactionType) {
        this.transactionType = transactionType;
    }

    public String getSourceType() {
        return sourceType;
    }

    public void setSourceType(String sourceType) {
        this.sourceType = sourceType;
    }

    public Long getSourceId() {
        return sourceId;
    }

    public void setSourceId(Long sourceId) {
        this.sourceId = sourceId;
    }

    public BigDecimal getTaxableAmount() {
        return taxableAmount;
    }

    public void setTaxableAmount(BigDecimal taxableAmount) {
        this.taxableAmount = taxableAmount;
    }

    public BigDecimal getCgst() {
        return cgst;
    }

    public void setCgst(BigDecimal cgst) {
        this.cgst = cgst;
    }

    public BigDecimal getSgst() {
        return sgst;
    }

    public void setSgst(BigDecimal sgst) {
        this.sgst = sgst;
    }

    public BigDecimal getIgst() {
        return igst;
    }

    public void setIgst(BigDecimal igst) {
        this.igst = igst;
    }

    public BigDecimal getCess() {
        return cess;
    }

    public void setCess(BigDecimal cess) {
        this.cess = cess;
    }

    public BigDecimal getTotalTax() {
        return totalTax;
    }

    public void setTotalTax(BigDecimal totalTax) {
        this.totalTax = totalTax;
    }

    public BigDecimal getGrandTotal() {
        return grandTotal;
    }

    public void setGrandTotal(BigDecimal grandTotal) {
        this.grandTotal = grandTotal;
    }

    public InvoiceStatus getStatus() {
        return status;
    }

    public void setStatus(InvoiceStatus status) {
        this.status = status;
    }

    public List<TaxInvoiceLine> getLines() {
        return lines;
    }

    public void setLines(List<TaxInvoiceLine> lines) {
        var copy = lines == null ? new ArrayList<TaxInvoiceLine>() : new ArrayList<>(lines);
        this.lines.clear(); this.lines.addAll(copy);
        this.lines.forEach(line -> line.setInvoice(this));
    }

    @JsonIgnore
    public Long getTenantId() {
        return tenantId;
    }

    public void setTenantId(Long tenantId) {
        this.tenantId = tenantId;
    }

    @Column(name = "reverse_charge", nullable = false)
private boolean reverseCharge = false;

public boolean isReverseCharge() {
    return reverseCharge;
}

public void setReverseCharge(boolean reverseCharge) {
    this.reverseCharge = reverseCharge;
}




// public InvoiceStatus getStatus() {
//     return status;
// }

// public void setStatus(InvoiceStatus status) {
//     this.status = status;
// }

    @Column(length = 30)
    private String supplyType = "TAXABLE";
    public String getSupplyType() { return supplyType; }
    public void setSupplyType(String value) { supplyType = value; }
    @jakarta.persistence.Lob
    private String issuerSnapshot;
    public String getIssuerSnapshot() { return issuerSnapshot; }
    public void setIssuerSnapshot(String value) { issuerSnapshot = value; }
    @jakarta.persistence.Lob
    private String partySnapshot;
    public String getPartySnapshot() { return partySnapshot; }
    public void setPartySnapshot(String value) { partySnapshot = value; }

    @Column(length=100)
    private String supplierDocumentNumber;
    public String getSupplierDocumentNumber() { return supplierDocumentNumber; }
    public void setSupplierDocumentNumber(String value) { supplierDocumentNumber = value; }

    @jakarta.persistence.Version
    @jakarta.persistence.Column(nullable=false,columnDefinition="bigint default 0")
    private Long version = 0L;
    public Long getVersion() { return version; }
    public void setVersion(Long value) { version = value; }

    @Column(length=2)
    private String supplierStateCode;
    public String getSupplierStateCode() { return supplierStateCode; }
    public void setSupplierStateCode(String value) { supplierStateCode = value; }
}
