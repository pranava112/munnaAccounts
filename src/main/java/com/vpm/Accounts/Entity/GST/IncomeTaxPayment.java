package com.vpm.Accounts.Entity.GST;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.vpm.Accounts.security.TenantEntityListener;
import jakarta.persistence.*;
import org.hibernate.annotations.TenantId;
import java.math.BigDecimal;
import java.time.LocalDate;

/** NEW: income-tax challan register (advance tax, self-assessment tax, regular assessment). */
@Entity
@Table(name = "income_tax_payments", uniqueConstraints = @UniqueConstraint(columnNames = {"tenant_id", "bsr_code", "challan_serial", "payment_date"}))
@EntityListeners(TenantEntityListener.class)
public class IncomeTaxPayment {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @TenantId @Column(name = "tenant_id", nullable = false, updatable = false) private Long tenantId;
    @Column(nullable = false) private int fyStart;
    @Column(nullable = false, length = 20) private String paymentType;     // ADVANCE | SELF_ASSESSMENT | REGULAR_ASSESSMENT
    @Column(name = "payment_date", nullable = false) private LocalDate paymentDate;
    @Column(nullable = false, precision = 19, scale = 2) private BigDecimal amount;
    @Column(name = "bsr_code", nullable = false, length = 7) private String bsrCode;
    @Column(name = "challan_serial", nullable = false, length = 10) private String challanSerial;

    public Long getId() { return id; }
    @JsonIgnore public Long getTenantId() { return tenantId; } public void setTenantId(Long v) { tenantId = v; }
    public int getFyStart() { return fyStart; } public void setFyStart(int v) { fyStart = v; }
    public String getPaymentType() { return paymentType; } public void setPaymentType(String v) { paymentType = v; }
    public LocalDate getPaymentDate() { return paymentDate; } public void setPaymentDate(LocalDate v) { paymentDate = v; }
    public BigDecimal getAmount() { return amount; } public void setAmount(BigDecimal v) { amount = v; }
    public String getBsrCode() { return bsrCode; } public void setBsrCode(String v) { bsrCode = v; }
    public String getChallanSerial() { return challanSerial; } public void setChallanSerial(String v) { challanSerial = v; }
}