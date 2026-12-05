// package com.vpm.Accounts.Entity.GST;


// import jakarta.persistence.*;
// import java.math.BigDecimal;
// import java.time.LocalDate;

// @Entity
// @Table(name = "tds_rules")
// public class TdsRule {

//     @Id
//     @GeneratedValue(strategy = GenerationType.IDENTITY)
//     private Long id;

//     private String section;

//     private String description;

//     private BigDecimal rate;

//     private BigDecimal threshold;

//     private LocalDate effectiveFrom;

//     private LocalDate effectiveTo;

//     private String payeeType;

//     private boolean active;

//     // getters/setters
// }



package com.vpm.Accounts.Entity.GST;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * REPLACES the empty TdsRule (it had no getters/setters so it could not be used).
 * Master data: load rows per law version. Do NOT hard-code sections in Java:
 * lawVersion = ITA_1961 (periods up to 31-Mar-2026) or ITA_2025 (Tax Year 2026-27 onwards);
 * 'section' holds whatever the applicable law calls it, 'legacySection' the old number for mapping.
 */
@Entity
@Table(name = "tds_rules")
public class TdsRule {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, length = 20) private String lawVersion = "ITA_1961";
    @Column(nullable = false, length = 20) private String section;
    @Column(length = 20) private String legacySection;
    private String description;
    @Column(nullable = false, precision = 8, scale = 4) private BigDecimal rate;
    @Column(precision = 8, scale = 4) private BigDecimal rateNoPan;          // null => higher of 2x rate and 20%
    @Column(precision = 19, scale = 2) private BigDecimal singleThreshold = BigDecimal.ZERO;
    @Column(precision = 19, scale = 2) private BigDecimal annualThreshold = BigDecimal.ZERO;
    @Column(length = 30) private String payeeType;                            // null = all payees
    @Column(nullable = false) private LocalDate effectiveFrom;
    private LocalDate effectiveTo;
    private boolean active = true;

    public Long getId() { return id; }
    public String getLawVersion() { return lawVersion; } public void setLawVersion(String v) { lawVersion = v; }
    public String getSection() { return section; } public void setSection(String v) { section = v; }
    public String getLegacySection() { return legacySection; } public void setLegacySection(String v) { legacySection = v; }
    public String getDescription() { return description; } public void setDescription(String v) { description = v; }
    public BigDecimal getRate() { return rate; } public void setRate(BigDecimal v) { rate = v; }
    public BigDecimal getRateNoPan() { return rateNoPan; } public void setRateNoPan(BigDecimal v) { rateNoPan = v; }
    public BigDecimal getSingleThreshold() { return singleThreshold; } public void setSingleThreshold(BigDecimal v) { singleThreshold = v; }
    public BigDecimal getAnnualThreshold() { return annualThreshold; } public void setAnnualThreshold(BigDecimal v) { annualThreshold = v; }
    public String getPayeeType() { return payeeType; } public void setPayeeType(String v) { payeeType = v; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; } public void setEffectiveFrom(LocalDate v) { effectiveFrom = v; }
    public LocalDate getEffectiveTo() { return effectiveTo; } public void setEffectiveTo(LocalDate v) { effectiveTo = v; }
    public boolean isActive() { return active; } public void setActive(boolean v) { active = v; }
}