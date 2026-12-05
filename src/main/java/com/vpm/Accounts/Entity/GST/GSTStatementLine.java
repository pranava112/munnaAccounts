package com.vpm.Accounts.Entity.GST;
import jakarta.persistence.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.vpm.Accounts.security.TenantEntityListener;
import org.hibernate.annotations.TenantId;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
@Entity
@Table(name="gst_statement_lines", uniqueConstraints=@UniqueConstraint(columnNames={"tenant_id","gstin","period","supplier_gstin","invoice_number","invoice_date","document_type"}))
@EntityListeners(TenantEntityListener.class)
public class GSTStatementLine {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @TenantId @Column(name="tenant_id",nullable=false,updatable=false) private Long tenantId;
    public Long getId() {return id;}
    @JsonIgnore public Long getTenantId() {return tenantId;}
    public void setTenantId(Long value) {tenantId=value;}
    @Column(nullable=false,length=15)
    private String gstin;
    public String getGstin() {return gstin;}
    public void setGstin(String value) {gstin=value;}
    @Column(nullable=false,length=7)
    private String period;
    public String getPeriod() {return period;}
    public void setPeriod(String value) {period=value;}
    @Column(nullable=false,length=15)
    private String supplierGstin;
    public String getSupplierGstin() {return supplierGstin;}
    public void setSupplierGstin(String value) {supplierGstin=value;}
    @Column(nullable=false,length=100)
    private String invoiceNumber;
    public String getInvoiceNumber() {return invoiceNumber;}
    public void setInvoiceNumber(String value) {invoiceNumber=value;}
    @Column(nullable=false)
    private LocalDate invoiceDate;
    public LocalDate getInvoiceDate() {return invoiceDate;}
    public void setInvoiceDate(LocalDate value) {invoiceDate=value;}
    @Column(precision=19,scale=2)
    private BigDecimal taxableAmount = BigDecimal.ZERO;
    public BigDecimal getTaxableAmount() {return taxableAmount;}
    public void setTaxableAmount(BigDecimal value) {taxableAmount=value;}
    @Column(precision=19,scale=2)
    private BigDecimal cgst = BigDecimal.ZERO;
    public BigDecimal getCgst() {return cgst;}
    public void setCgst(BigDecimal value) {cgst=value;}
    @Column(precision=19,scale=2)
    private BigDecimal sgst = BigDecimal.ZERO;
    public BigDecimal getSgst() {return sgst;}
    public void setSgst(BigDecimal value) {sgst=value;}
    @Column(precision=19,scale=2)
    private BigDecimal igst = BigDecimal.ZERO;
    public BigDecimal getIgst() {return igst;}
    public void setIgst(BigDecimal value) {igst=value;}
    @Column(precision=19,scale=2)
    private BigDecimal cess = BigDecimal.ZERO;
    public BigDecimal getCess() {return cess;}
    public void setCess(BigDecimal value) {cess=value;}
    
    private Boolean eligible = true;
    public Boolean getEligible() {return eligible;}
    public void setEligible(Boolean value) {eligible=value;}
    @Column(nullable=false,length=16)
    private String documentType = "INVOICE";
    public String getDocumentType() {return documentType;}
    public void setDocumentType(String value) {documentType=value;}
}
