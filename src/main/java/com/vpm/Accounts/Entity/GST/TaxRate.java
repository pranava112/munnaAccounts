package com.vpm.Accounts.Entity.GST;


import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "tax_rates")
@jakarta.persistence.EntityListeners(com.vpm.Accounts.security.TenantEntityListener.class)
public class TaxRate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String name;

    @Column(nullable = false, precision = 10, scale = 4)
    private BigDecimal rate;

    private LocalDate effectiveFrom;

    private LocalDate effectiveTo;

    private boolean active;

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public BigDecimal getRate() {
        return rate;
    }

    public void setRate(BigDecimal rate) {
        this.rate = rate;
    }

    public LocalDate getEffectiveFrom() {
        return effectiveFrom;
    }

    public void setEffectiveFrom(LocalDate effectiveFrom) {
        this.effectiveFrom = effectiveFrom;
    }

    public LocalDate getEffectiveTo() {
        return effectiveTo;
    }

    public void setEffectiveTo(LocalDate effectiveTo) {
        this.effectiveTo = effectiveTo;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    @org.hibernate.annotations.TenantId @Column(name="tenant_id",updatable=false) @com.fasterxml.jackson.annotation.JsonIgnore
    private Long tenantId;
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long value) { tenantId = value; }
    @Column(length=8)
    private String hsnSacCode;
    public String getHsnSacCode() { return hsnSacCode; }
    public void setHsnSacCode(String value) { hsnSacCode = value; }
    @Column(precision=10,scale=4)
    private BigDecimal cessRate = BigDecimal.ZERO;
    public BigDecimal getCessRate() { return cessRate; }
    public void setCessRate(BigDecimal value) { cessRate = value; }
}
