package com.vpm.Accounts.Entity.GST;
import java.time.LocalDate;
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
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
@Entity
@Table(name="gst_filing_records", uniqueConstraints=@UniqueConstraint(columnNames={"tenant_id","gstin","period","return_type"}))
@EntityListeners(TenantEntityListener.class)
public class GSTFilingRecord {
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
    @Column(nullable=false,length=10)
    private String returnType;
    public String getReturnType() {return returnType;}
    public void setReturnType(String value) {returnType=value;}
    @Column(nullable=false,length=15)
    private String arn;
    public String getArn() {return arn;}
    public void setArn(String value) {arn=value;}
    @Column(nullable=false)
    private LocalDate filingDate;
    public LocalDate getFilingDate() {return filingDate;}
    public void setFilingDate(LocalDate value) {filingDate=value;}
    
    private String recordedBy;
    public String getRecordedBy() {return recordedBy;}
    public void setRecordedBy(String value) {recordedBy=value;}
    
    private LocalDateTime recordedAt;
    public LocalDateTime getRecordedAt() {return recordedAt;}
    public void setRecordedAt(LocalDateTime value) {recordedAt=value;}
    @Lob
    private String snapshot;
    public String getSnapshot() {return snapshot;}
    public void setSnapshot(String value) {snapshot=value;}
}
