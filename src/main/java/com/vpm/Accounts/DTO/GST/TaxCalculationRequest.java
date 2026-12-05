package com.vpm.Accounts.DTO.GST;

import java.math.BigDecimal;
import java.time.LocalDate;

public class TaxCalculationRequest {
    private BigDecimal amount;
    private BigDecimal rate;
    private LocalDate transactionDate;
    private String reference;
    private String partyName;
    private String direction;
    private String section;
    private String partyPan;
    private String collectorTan;
    private String partyCategory;
    private BigDecimal taxDeposited;
    private LocalDate challanDate;
    private String challanBsrCode;
    private String challanSerialNumber;
    private String creditReference;

    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public BigDecimal getRate() { return rate; }
    public void setRate(BigDecimal rate) { this.rate = rate; }
    public LocalDate getTransactionDate() { return transactionDate; }
    public void setTransactionDate(LocalDate transactionDate) { this.transactionDate = transactionDate; }
    public String getReference() { return reference; }
    public void setReference(String reference) { this.reference = reference; }
    public String getPartyName() { return partyName; }
    public void setPartyName(String partyName) { this.partyName = partyName; }
    public String getDirection() { return direction; }
    public void setDirection(String direction) { this.direction = direction; }
    public String getSection() { return section; }
    public void setSection(String section) { this.section = section; }
    public String getPartyPan() { return partyPan; }
    public void setPartyPan(String partyPan) { this.partyPan = partyPan; }
    public String getCollectorTan() { return collectorTan; }
    public void setCollectorTan(String collectorTan) { this.collectorTan = collectorTan; }
    public String getPartyCategory() { return partyCategory; }
    public void setPartyCategory(String partyCategory) { this.partyCategory = partyCategory; }
    public BigDecimal getTaxDeposited() { return taxDeposited; }
    public void setTaxDeposited(BigDecimal taxDeposited) { this.taxDeposited = taxDeposited; }
    public LocalDate getChallanDate() { return challanDate; }
    public void setChallanDate(LocalDate challanDate) { this.challanDate = challanDate; }
    public String getChallanBsrCode() { return challanBsrCode; }
    public void setChallanBsrCode(String challanBsrCode) { this.challanBsrCode = challanBsrCode; }
    public String getChallanSerialNumber() { return challanSerialNumber; }
    public void setChallanSerialNumber(String challanSerialNumber) { this.challanSerialNumber = challanSerialNumber; }
    public String getCreditReference() { return creditReference; }
    public void setCreditReference(String creditReference) { this.creditReference = creditReference; }
}
