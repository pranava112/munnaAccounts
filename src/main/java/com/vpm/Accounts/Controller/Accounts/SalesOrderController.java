package com.vpm.Accounts.Controller.Accounts;

import com.vpm.Accounts.Entity.SalesOrder;
import com.vpm.Accounts.Service.SalesOrderService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/sales-orders")
@CrossOrigin("*")
public class SalesOrderController {
    private final SalesOrderService service;

    public SalesOrderController(SalesOrderService service) {
        this.service = service;
    }

    @GetMapping
    public List<SalesOrder> findAll() {
        return service.findAll();
    }

    @GetMapping("/{id}")
    public SalesOrder findById(@PathVariable Long id) {
        return service.findById(id);
    }

    @PostMapping
    public ResponseEntity<SalesOrder> create(@RequestBody SalesOrder order) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(order));
    }

    @PutMapping("/{id}")
    public SalesOrder update(@PathVariable Long id, @RequestBody SalesOrder order) {
        return service.update(id, order);
    }

    @PostMapping("/{id}/confirm")
    public SalesOrder confirm(@PathVariable Long id) {
        return service.confirm(id);
    }

    @PostMapping("/{id}/cancel")
    public SalesOrder cancel(@PathVariable Long id, @RequestBody CancellationRequest request) {
        return service.cancel(id, request.reason());
    }

    public record CancellationRequest(String reason) {}

    @PostMapping("/{id}/convert")
    public SalesOrder convert(@PathVariable Long id) {
        return service.convertToSale(id);
    }

    @PostMapping("/{id}/fulfill")
    public SalesOrder fulfill(@PathVariable Long id, @RequestBody FulfillmentRequest request) {
        return service.fulfill(id, request.voucherNumber(), request.transactionId());
    }

    public record FulfillmentRequest(String voucherNumber, Long transactionId) {}

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException error) {
        return ResponseEntity.badRequest().body(Map.of("message",
                error.getMessage() == null ? "Invalid sales order" : error.getMessage()));
    }
}
