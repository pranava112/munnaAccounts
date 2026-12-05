package com.vpm.Accounts.Controller.Inventory;

import com.vpm.Accounts.Entity.StockLedgerEntry;
import com.vpm.Accounts.Entity.Warehouse;
import com.vpm.Accounts.Service.Inventory.InventoryLedgerResponse;
import com.vpm.Accounts.Service.Inventory.InventoryLedgerService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/inventory")
public class InventoryLedgerController {
    private final InventoryLedgerService inventoryLedgerService;

    public InventoryLedgerController(InventoryLedgerService inventoryLedgerService) {
        this.inventoryLedgerService = inventoryLedgerService;
    }

    @GetMapping("/warehouses")
    public List<Warehouse> warehouses() {
        return inventoryLedgerService.warehouses();
    }

    @PostMapping("/warehouses")
    @ResponseStatus(HttpStatus.CREATED)
    public Warehouse createWarehouse(@Valid @RequestBody WarehouseRequest request) {
        return inventoryLedgerService.createWarehouse(
                request.name(), request.code(), request.address());
    }

    @GetMapping("/ledger")
    public List<InventoryLedgerResponse.LedgerEntry> ledger(
            @RequestParam(required = false) Long productId,
            @RequestParam(required = false) Long warehouseId) {
        return inventoryLedgerService.ledger(productId, warehouseId);
    }

    @GetMapping("/warehouse-stocks")
    public List<InventoryLedgerResponse.WarehouseBalance> stocks(
            @RequestParam(required = false) Long warehouseId) {
        return inventoryLedgerService.stocks(warehouseId);
    }

    @PostMapping("/adjustments")
    @ResponseStatus(HttpStatus.CREATED)
    public InventoryLedgerResponse.LedgerEntry adjustment(@Valid @RequestBody AdjustmentRequest request) {
        return inventoryLedgerService.adjust(
                request.productId(), request.warehouseId(), request.direction(),
                request.quantity(), request.unitCost(), request.note());
    }

    @PostMapping("/transfers")
    @ResponseStatus(HttpStatus.CREATED)
    public List<InventoryLedgerResponse.LedgerEntry> transfer(@Valid @RequestBody TransferRequest request) {
        return inventoryLedgerService.transfer(
                request.productId(), request.sourceWarehouseId(), request.targetWarehouseId(),
                request.quantity(), request.reference(), request.note());
    }

    public record WarehouseRequest(
            @NotBlank String name,
            @NotBlank String code,
            String address) {}

    public record AdjustmentRequest(
            @NotNull Long productId,
            Long warehouseId,
            @NotBlank String direction,
            @NotNull @Positive BigDecimal quantity,
            BigDecimal unitCost,
            String note) {}

    public record TransferRequest(
            @NotNull Long productId,
            @NotNull Long sourceWarehouseId,
            @NotNull Long targetWarehouseId,
            @NotNull @Positive BigDecimal quantity,
            String reference,
            String note) {}
}
