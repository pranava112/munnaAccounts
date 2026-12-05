package com.vpm.Accounts.Controller.Accounts;

import com.vpm.Accounts.Entity.PurchaseOrder;
import com.vpm.Accounts.Service.PurchaseOrderService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/purchase-orders")
@CrossOrigin("*")
public class PurchaseOrderController {
    private final PurchaseOrderService service;

    public PurchaseOrderController(PurchaseOrderService service) {
        this.service = service;
    }

    @GetMapping
    public List<PurchaseOrder> findAll() {
        return service.findAll();
    }

    @GetMapping("/{id}")
    public PurchaseOrder findById(@PathVariable Long id) {
        return service.findById(id);
    }

    @PostMapping
    public ResponseEntity<PurchaseOrder> create(@RequestBody PurchaseOrder order) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(order));
    }

    @PutMapping("/{id}")
    public PurchaseOrder update(@PathVariable Long id, @RequestBody PurchaseOrder order) {
        return service.update(id, order);
    }

    @PostMapping("/{id}/confirm")
    public PurchaseOrder confirm(@PathVariable Long id) {
        return service.confirm(id);
    }

    @PostMapping("/{id}/cancel")
    public PurchaseOrder cancel(@PathVariable Long id, @RequestBody CancellationRequest request) {
        return service.cancel(id, request.reason());
    }

    public record CancellationRequest(String reason) {}

    @PostMapping("/{id}/convert")
    public PurchaseOrder convert(@PathVariable Long id) {
        return service.convertToPurchase(id);
    }

    @PostMapping("/{id}/fulfill")
    public PurchaseOrder fulfill(@PathVariable Long id, @RequestBody FulfillmentRequest request) {
        return service.fulfill(id, request.voucherNumber(), request.transactionId());
    }

    public record FulfillmentRequest(String voucherNumber, Long transactionId) {}

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException error) {
        return ResponseEntity.badRequest().body(Map.of("message",
                error.getMessage() == null ? "Invalid purchase order" : error.getMessage()));
    }
}
