package com.vpm.Accounts.Entity.GST;
import jakarta.persistence.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.vpm.Accounts.security.TenantEntityListener;
import org.hibernate.annotations.TenantId;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
@Entity
@Table(name="gst_payments", uniqueConstraints=@UniqueConstraint(columnNames={"tenant_id","reference"}))
@EntityListeners(TenantEntityListener.class)
public class GSTPayment {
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
    @Column(nullable=false,length=100)
    private String reference;
    public String getReference() {return reference;}
    public void setReference(String value) {reference=value;}
    @Column(nullable=false)
    private LocalDate paymentDate;
    public LocalDate getPaymentDate() {return paymentDate;}
    public void setPaymentDate(LocalDate value) {paymentDate=value;}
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
    
    private String recordedBy;
    public String getRecordedBy() {return recordedBy;}
    public void setRecordedBy(String value) {recordedBy=value;}
    
    private LocalDateTime recordedAt;
    public LocalDateTime getRecordedAt() {return recordedAt;}
    public void setRecordedAt(LocalDateTime value) {recordedAt=value;}
}
