package com.vpm.Accounts.Entity;

import java.math.BigDecimal;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Column;

/** A bill adjustment owned by one journal voucher. */
@Embeddable
public class BillAllocation {
    private String billType;
    private Long billId;
    @Column(precision = 19, scale = 2)
    private BigDecimal amount;

    public String getBillType() { return billType; }
    public void setBillType(String value) { billType = value; }
    public Long getBillId() { return billId; }
    public void setBillId(Long value) { billId = value; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal value) { amount = value; }
}
