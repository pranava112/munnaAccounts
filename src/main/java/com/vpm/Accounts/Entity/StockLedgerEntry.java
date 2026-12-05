package com.vpm.Accounts.Entity;

import com.vpm.Accounts.Enum.InventoryVoucherType;
import com.vpm.Accounts.security.TenantEntityListener;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.TenantId;

import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "stock_ledger_entries")
@EntityListeners(TenantEntityListener.class)
public class StockLedgerEntry {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "entry_date", nullable = false)
    private LocalDate entryDate;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "warehouse_id", nullable = false)
    private Warehouse warehouse;

    @Enumerated(EnumType.STRING)
    @Column(name = "voucher_type", nullable = false, length = 32)
    private InventoryVoucherType voucherType;

    @Column(name = "voucher_number", nullable = false, length = 100)
    private String voucherNumber;

    @Column(name = "in_quantity", nullable = false, precision = 19, scale = 4)
    private BigDecimal inQuantity = BigDecimal.ZERO;

    @Column(name = "out_quantity", nullable = false, precision = 19, scale = 4)
    private BigDecimal outQuantity = BigDecimal.ZERO;

    @Column(name = "unit_cost", nullable = false, precision = 19, scale = 4)
    private BigDecimal unitCost = BigDecimal.ZERO;

    @Column(name = "movement_value", nullable = false, precision = 19, scale = 4)
    private BigDecimal movementValue = BigDecimal.ZERO;

    @Column(name = "running_quantity", nullable = false, precision = 19, scale = 4)
    private BigDecimal runningQuantity = BigDecimal.ZERO;

    @Column(name = "running_value", nullable = false, precision = 19, scale = 4)
    private BigDecimal runningValue = BigDecimal.ZERO;

    @Column(length = 500)
    private String note;

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private Long tenantId;

    public Long getId() { return id; }
    public LocalDate getEntryDate() { return entryDate; }
    public void setEntryDate(LocalDate entryDate) { this.entryDate = entryDate; }
    public Product getProduct() { return product; }
    public void setProduct(Product product) { this.product = product; }
    public Warehouse getWarehouse() { return warehouse; }
    public void setWarehouse(Warehouse warehouse) { this.warehouse = warehouse; }
    public InventoryVoucherType getVoucherType() { return voucherType; }
    public void setVoucherType(InventoryVoucherType voucherType) { this.voucherType = voucherType; }
    public String getVoucherNumber() { return voucherNumber; }
    public void setVoucherNumber(String voucherNumber) { this.voucherNumber = voucherNumber; }
    public BigDecimal getInQuantity() { return inQuantity; }
    public void setInQuantity(BigDecimal inQuantity) { this.inQuantity = inQuantity; }
    public BigDecimal getOutQuantity() { return outQuantity; }
    public void setOutQuantity(BigDecimal outQuantity) { this.outQuantity = outQuantity; }
    public BigDecimal getUnitCost() { return unitCost; }
    public void setUnitCost(BigDecimal unitCost) { this.unitCost = unitCost; }
    public BigDecimal getMovementValue() { return movementValue; }
    public void setMovementValue(BigDecimal movementValue) { this.movementValue = movementValue; }
    public BigDecimal getRunningQuantity() { return runningQuantity; }
    public void setRunningQuantity(BigDecimal runningQuantity) { this.runningQuantity = runningQuantity; }
    public BigDecimal getRunningValue() { return runningValue; }
    public void setRunningValue(BigDecimal runningValue) { this.runningValue = runningValue; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
}
