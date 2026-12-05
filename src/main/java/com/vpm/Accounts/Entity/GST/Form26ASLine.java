package com.vpm.Accounts.Entity.GST;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.vpm.Accounts.security.TenantEntityListener;
import jakarta.persistence.*;
import org.hibernate.annotations.TenantId;
import java.math.BigDecimal;
import java.time.LocalDate;

/** NEW: one deductor/section line imported from Form 26AS / AIS (snapshot per financial year). */
@Entity
@Table(name = "form26as_lines")
@EntityListeners(TenantEntityListener.class)
public class Form26ASLine {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @TenantId @Column(name = "tenant_id", nullable = false, updatable = false) private Long tenantId;
    @Column(nullable = false) private int fyStart;
    @Column(nullable = false, length = 10) private String deductorTan;
    private String deductorName;
    @Column(nullable = false, length = 20) private String section;
    private LocalDate transactionDate;
    @Column(precision = 19, scale = 2) private BigDecimal amountPaid = BigDecimal.ZERO;
    @Column(precision = 19, scale = 2) private BigDecimal taxDeducted = BigDecimal.ZERO;
    @Column(precision = 19, scale = 2) private BigDecimal taxDeposited = BigDecimal.ZERO;
    @Column(length = 5) private String bookingStatus;

    public Long getId() { return id; }
    @JsonIgnore public Long getTenantId() { return tenantId; } public void setTenantId(Long v) { tenantId = v; }
    public int getFyStart() { return fyStart; } public void setFyStart(int v) { fyStart = v; }
    public String getDeductorTan() { return deductorTan; } public void setDeductorTan(String v) { deductorTan = v; }
    public String getDeductorName() { return deductorName; } public void setDeductorName(String v) { deductorName = v; }
    public String getSection() { return section; } public void setSection(String v) { section = v; }
    public LocalDate getTransactionDate() { return transactionDate; } public void setTransactionDate(LocalDate v) { transactionDate = v; }
    public BigDecimal getAmountPaid() { return amountPaid; } public void setAmountPaid(BigDecimal v) { amountPaid = v; }
    public BigDecimal getTaxDeducted() { return taxDeducted; } public void setTaxDeducted(BigDecimal v) { taxDeducted = v; }
    public BigDecimal getTaxDeposited() { return taxDeposited; } public void setTaxDeposited(BigDecimal v) { taxDeposited = v; }
    public String getBookingStatus() { return bookingStatus; } public void setBookingStatus(String v) { bookingStatus = v; }
}