package com.vpm.Accounts.DTO;

// package com.vpm.Accounts.DTO;

import java.math.BigDecimal;

public class MonthlySalesPurchaseDTO {

    private String month;
    private int monthNumber;

    private BigDecimal purchases;
    private BigDecimal sales;

    public MonthlySalesPurchaseDTO() {
    }

    public MonthlySalesPurchaseDTO(
            String month,
            int monthNumber,
            BigDecimal purchases,
            BigDecimal sales) {

        this.month = month;
        this.monthNumber = monthNumber;
        this.purchases = purchases;
        this.sales = sales;
    }

    public String getMonth() {
        return month;
    }

    public void setMonth(String month) {
        this.month = month;
    }

    public int getMonthNumber() {
        return monthNumber;
    }

    public void setMonthNumber(int monthNumber) {
        this.monthNumber = monthNumber;
    }

    public BigDecimal getPurchases() {
        return purchases;
    }

    public void setPurchases(BigDecimal purchases) {
        this.purchases = purchases;
    }

    public BigDecimal getSales() {
        return sales;
    }

    public void setSales(BigDecimal sales) {
        this.sales = sales;
    }
}
