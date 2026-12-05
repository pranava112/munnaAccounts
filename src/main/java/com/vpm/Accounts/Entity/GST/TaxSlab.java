package com.vpm.Accounts.Entity.GST;

import jakarta.persistence.*;
import java.math.BigDecimal;

/**
 * NEW: slab / flat-rate master. Load from the official Finance Act / Income-tax Act tables per
 * taxYear ("2025-26", "2026-27"), entityType (INDIVIDUAL, HUF, FIRM, LLP, COMPANY, TRUST) and
 * regime (OLD, NEW, NA). A flat rate is a single slab (0 .. null). Nothing is hard-coded in Java.
 */
@Entity
@Table(name = "income_tax_slabs")
public class TaxSlab {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, length = 10) private String taxYear;
    @Column(nullable = false, length = 20) private String entityType;
    @Column(nullable = false, length = 5) private String regime = "NA";
    @Column(nullable = false, precision = 19, scale = 2) private BigDecimal lowerLimit;
    @Column(precision = 19, scale = 2) private BigDecimal upperLimit;
    @Column(nullable = false, precision = 8, scale = 4) private BigDecimal ratePercent;

    public Long getId() { return id; }
    public String getTaxYear() { return taxYear; } public void setTaxYear(String v) { taxYear = v; }
    public String getEntityType() { return entityType; } public void setEntityType(String v) { entityType = v; }
    public String getRegime() { return regime; } public void setRegime(String v) { regime = v; }
    public BigDecimal getLowerLimit() { return lowerLimit; } public void setLowerLimit(BigDecimal v) { lowerLimit = v; }
    public BigDecimal getUpperLimit() { return upperLimit; } public void setUpperLimit(BigDecimal v) { upperLimit = v; }
    public BigDecimal getRatePercent() { return ratePercent; } public void setRatePercent(BigDecimal v) { ratePercent = v; }
}