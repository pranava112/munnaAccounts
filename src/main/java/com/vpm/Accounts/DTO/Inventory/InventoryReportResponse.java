package com.vpm.Accounts.DTO.Inventory;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
// import java.util.Objects;

public class InventoryReportResponse 
{
    private String reportName;
    private String fromDate;
    private String toDate;
    private BigDecimal totalQuantity = BigDecimal.ZERO;
    private BigDecimal totalSales= BigDecimal.ZERO;
    private BigDecimal totalPurchases= BigDecimal.ZERO;
    private BigDecimal totalStockValue = BigDecimal.ZERO;
    private BigDecimal totalDiscount = BigDecimal.ZERO;

    private BigDecimal totalCost = BigDecimal.ZERO;
    private BigDecimal totalProfit = BigDecimal.ZERO;

    private long totalItems;
    private List<Map<String,Object>> rows;

    public String getReportName(){return reportName;}
    public void setReportName(String reportName){this.reportName=reportName;}


    public String getFromDate(){return fromDate;}
    public void setFromDate(String fromDate){this.fromDate=fromDate;}

    public String getToDate(){return toDate;}
    public void setToDate(String toDate){this.toDate=toDate;}

     public BigDecimal getTotalQuantity(){return totalQuantity;}
    public void setTotalQuantity(BigDecimal totalQuantity){this.totalQuantity=totalQuantity;}

     public BigDecimal getTotalSales(){return totalSales;}
    public void setTotalSales(BigDecimal totalSales){this.totalSales=totalSales;}

     public BigDecimal getTotalPurchases(){return totalPurchases;}
    public void setTotalPurchases(BigDecimal totalPurchases){this.totalPurchases=totalPurchases;}

     public BigDecimal getTotalStockValue(){return totalStockValue;}
    public void setTotalStockValue(BigDecimal totalStockValue){this.totalStockValue=totalStockValue;}

     public BigDecimal getTotalDiscount(){return totalDiscount;}
    public void setTotalDiscount(BigDecimal totalDiscount){this.totalDiscount=totalDiscount;}



     public BigDecimal getTotalCost(){return totalCost;}
    public void setTotalCost(BigDecimal totalCost){this.totalCost=totalCost;}

     public BigDecimal getTotalProfit(){return totalProfit;}
    public void setTotalProfit(BigDecimal totalProfit){this.totalProfit=totalProfit;}



     public long getTotalItems(){return totalItems;}
    public void setTotalItems(long totalItems){this.totalItems=totalItems;}

     public  List<Map<String,Object>> getRows(){return rows;}
    public void setRows( List<Map<String,Object>> rows){this.rows=rows;}

    



    
}
