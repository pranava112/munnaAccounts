package com.vpm.Accounts.Entity.GST;

import com.vpm.Accounts.security.TenantEntityListener;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import org.hibernate.annotations.TenantId;

import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "tax_deduction_transactions")
@EntityListeners(TenantEntityListener.class)
public class TdsTransaction {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "transaction_type", nullable = false, length = 3)
    private String type;

    @Column(length = 12)
    private String direction;

    @Column(nullable = false)
    private LocalDate transactionDate;

    private String reference;
    private String partyName;

    @Column(length = 10)
    private String section;

    @Column(length = 10)
    private String partyPan;

    @Column(length = 10)
    private String collectorTan;

    @Column(length = 20)
    private String partyCategory;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal taxableAmount;

    @Column(nullable = false, precision = 8, scale = 4)
    private BigDecimal rate;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal taxAmount;

    @Column(precision = 19, scale = 2)
    private BigDecimal taxDeposited = BigDecimal.ZERO;

    private LocalDate challanDate;

    @Column(length = 20)
    private String challanBsrCode;

    @Column(length = 20)
    private String challanSerialNumber;

    @Column(length = 40)
    private String creditReference;

    @Column(length = 20)
    private String status;

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private Long tenantId;

    public Long getId() { return id; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getDirection() { return direction; }
    public void setDirection(String direction) { this.direction = direction; }
    public LocalDate getTransactionDate() { return transactionDate; }
    public void setTransactionDate(LocalDate transactionDate) { this.transactionDate = transactionDate; }
    public String getReference() { return reference; }
    public void setReference(String reference) { this.reference = reference; }
    public String getPartyName() { return partyName; }
    public void setPartyName(String partyName) { this.partyName = partyName; }
    public String getSection() { return section; }
    public void setSection(String section) { this.section = section; }
    public String getPartyPan() { return partyPan; }
    public void setPartyPan(String partyPan) { this.partyPan = partyPan; }
    public String getCollectorTan() { return collectorTan; }
    public void setCollectorTan(String collectorTan) { this.collectorTan = collectorTan; }
    public String getPartyCategory() { return partyCategory; }
    public void setPartyCategory(String partyCategory) { this.partyCategory = partyCategory; }
    public BigDecimal getTaxableAmount() { return taxableAmount; }
    public void setTaxableAmount(BigDecimal taxableAmount) { this.taxableAmount = taxableAmount; }
    public BigDecimal getRate() { return rate; }
    public void setRate(BigDecimal rate) { this.rate = rate; }
    public BigDecimal getTaxAmount() { return taxAmount; }
    public void setTaxAmount(BigDecimal taxAmount) { this.taxAmount = taxAmount; }
    public BigDecimal getTaxDeposited() { return taxDeposited == null ? BigDecimal.ZERO : taxDeposited; }
    public void setTaxDeposited(BigDecimal taxDeposited) { this.taxDeposited = taxDeposited; }
    public LocalDate getChallanDate() { return challanDate; }
    public void setChallanDate(LocalDate challanDate) { this.challanDate = challanDate; }
    public String getChallanBsrCode() { return challanBsrCode; }
    public void setChallanBsrCode(String challanBsrCode) { this.challanBsrCode = challanBsrCode; }
    public String getChallanSerialNumber() { return challanSerialNumber; }
    public void setChallanSerialNumber(String challanSerialNumber) { this.challanSerialNumber = challanSerialNumber; }
    public String getCreditReference() { return creditReference; }
    public void setCreditReference(String creditReference) { this.creditReference = creditReference; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    @JsonIgnore
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
}
