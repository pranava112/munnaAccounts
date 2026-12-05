package com.vpm.Accounts.Controller.Inventory;

import com.vpm.Accounts.Entity.InventoryAlert;
import com.vpm.Accounts.Entity.ProductBatch;
import com.vpm.Accounts.Entity.ProductSerialNumber;
import com.vpm.Accounts.Entity.UnitConversion;
import com.vpm.Accounts.Service.Inventory.InventoryTraceabilityService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/inventory")
public class InventoryTraceabilityController {
    private final InventoryTraceabilityService service;

    public InventoryTraceabilityController(InventoryTraceabilityService service) {
        this.service = service;
    }

    @PostMapping("/batches")
    @ResponseStatus(HttpStatus.CREATED)
    public ProductBatch createBatch(@Valid @RequestBody BatchRequest request) {
        return service.createBatch(request.productId(), request.warehouseId(),
                request.batchNumber(), request.manufacturingDate(), request.expiryDate(),
                request.quantity(), request.mrp(), request.costPrice());
    }

    @GetMapping("/batches/expiring")
    public List<ProductBatch> expiringBatches(
            @RequestParam(defaultValue = "30") int withinDays) {
        return service.expiringBatches(withinDays);
    }

    @PostMapping("/serials")
    @ResponseStatus(HttpStatus.CREATED)
    public ProductSerialNumber registerSerial(@Valid @RequestBody SerialRequest request) {
        return service.registerSerial(request.productId(), request.warehouseId(),
                request.batchId(), request.serialNumber(), request.status());
    }

    @GetMapping("/serials")
    public List<ProductSerialNumber> serials(
            @RequestParam Long productId,
            @RequestParam(required = false) String status) {
        return service.serials(productId, status);
    }

    @PutMapping("/serials/{id}/status")
    public ProductSerialNumber updateSerialStatus(
            @PathVariable Long id, @Valid @RequestBody SerialStatusRequest request) {
        return service.updateSerialStatus(id, request.status());
    }

    @PostMapping("/unit-conversions")
    @ResponseStatus(HttpStatus.CREATED)
    public UnitConversion createConversion(@Valid @RequestBody ConversionRequest request) {
        return service.createConversion(request.productId(), request.fromUnitId(),
                request.toUnitId(), request.factor());
    }

    @GetMapping("/products/{productId}/unit-conversions")
    public List<UnitConversion> conversions(@PathVariable Long productId) {
        return service.conversions(productId);
    }

    @GetMapping("/alerts")
    public List<InventoryAlert> alerts() {
        return service.openAlerts();
    }

    public record BatchRequest(
            @NotNull Long productId,
            @NotNull Long warehouseId,
            @NotBlank String batchNumber,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate manufacturingDate,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate expiryDate,
            @NotNull @Positive BigDecimal quantity,
            BigDecimal mrp,
            BigDecimal costPrice) {}

    public record SerialRequest(
            @NotNull Long productId,
            @NotNull Long warehouseId,
            Long batchId,
            @NotBlank String serialNumber,
            String status) {}

    public record SerialStatusRequest(@NotBlank String status) {}

    public record ConversionRequest(
            @NotNull Long productId,
            @NotNull Long fromUnitId,
            @NotNull Long toUnitId,
            @NotNull @Positive BigDecimal factor) {}
}
