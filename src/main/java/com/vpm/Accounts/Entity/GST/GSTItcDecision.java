package com.vpm.Accounts.Entity.GST;
import java.time.LocalDateTime;

import org.hibernate.annotations.TenantId;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.vpm.Accounts.security.TenantEntityListener;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
@Entity
@Table(name="gst_itc_decisions", uniqueConstraints=@UniqueConstraint(columnNames={"tenant_id","invoice_id"}))
@EntityListeners(TenantEntityListener.class)
public class GSTItcDecision {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @TenantId @Column(name="tenant_id",nullable=false,updatable=false) private Long tenantId;
    public Long getId() {return id;}
    @JsonIgnore public Long getTenantId() {return tenantId;}
    public void setTenantId(Long value) {tenantId=value;}
    @Column(nullable=false)
    private Long invoiceId;
    public Long getInvoiceId() {return invoiceId;}
    public void setInvoiceId(Long value) {invoiceId=value;}
    @Column(nullable=false)
    private String status = "PENDING";
    public String getStatus() {return status;}
    public void setStatus(String value) {status=value;}
    @Column(length=2000)
    private String reason;
    public String getReason() {return reason;}
    public void setReason(String value) {reason=value;}
    
    private String reviewedBy;
    public String getReviewedBy() {return reviewedBy;}
    public void setReviewedBy(String value) {reviewedBy=value;}
    
    private LocalDateTime reviewedAt;
    public LocalDateTime getReviewedAt() {return reviewedAt;}
    public void setReviewedAt(LocalDateTime value) {reviewedAt=value;}
    @Column(length=64)
    private String invoiceFingerprint;
    public String getInvoiceFingerprint() {return invoiceFingerprint;}
    public void setInvoiceFingerprint(String value) {invoiceFingerprint=value;}
}
