package com.vpm.Accounts.Service.Inventory;

import com.vpm.Accounts.Entity.StockLedgerEntry;
import com.vpm.Accounts.Entity.WarehouseStock;

import java.math.BigDecimal;
import java.time.LocalDate;

public final class InventoryLedgerResponse {
    private InventoryLedgerResponse() {}

    public record Reference(Long id, String name) {}

    public record LedgerEntry(
            Long id,
            LocalDate entryDate,
            Reference product,
            Reference warehouse,
            String voucherType,
            String voucherNumber,
            BigDecimal inQuantity,
            BigDecimal outQuantity,
            BigDecimal unitCost,
            BigDecimal movementValue,
            BigDecimal runningQuantity,
            BigDecimal runningValue,
            String note) {
        public static LedgerEntry from(StockLedgerEntry entry) {
            return new LedgerEntry(
                    entry.getId(),
                    entry.getEntryDate(),
                    new Reference(entry.getProduct().getId(), entry.getProduct().getName()),
                    new Reference(entry.getWarehouse().getId(), entry.getWarehouse().getName()),
                    entry.getVoucherType().name(),
                    entry.getVoucherNumber(),
                    entry.getInQuantity(),
                    entry.getOutQuantity(),
                    entry.getUnitCost(),
                    entry.getMovementValue(),
                    entry.getRunningQuantity(),
                    entry.getRunningValue(),
                    entry.getNote());
        }
    }

    public record WarehouseBalance(
            Long id,
            Reference product,
            Reference warehouse,
            BigDecimal quantity,
            BigDecimal averageUnitCost,
            BigDecimal stockValue) {
        public static WarehouseBalance from(WarehouseStock stock) {
            return new WarehouseBalance(
                    stock.getId(),
                    new Reference(stock.getProduct().getId(), stock.getProduct().getName()),
                    new Reference(stock.getWarehouse().getId(), stock.getWarehouse().getName()),
                    stock.getQuantity(),
                    stock.getAverageUnitCost(),
                    stock.getStockValue());
        }
    }
}
