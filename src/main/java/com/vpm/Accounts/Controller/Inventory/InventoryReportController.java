package com.vpm.Accounts.Controller.Inventory;

import com.vpm.Accounts.DTO.Inventory.InventoryReportResponse;
import com.vpm.Accounts.Service.Inventory.InventoryReportService;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/inventory")
@CrossOrigin(origins = "*")
public class InventoryReportController {

    private final InventoryReportService inventoryReportService;

    public InventoryReportController(
            InventoryReportService inventoryReportService) {
        this.inventoryReportService = inventoryReportService;
    }

    @GetMapping("/summary")
    public ResponseEntity<InventoryReportResponse> stockSummary() {
        return ResponseEntity.ok(
                inventoryReportService.stockSummary()
        );
    }

    @GetMapping("/stock-details")
    public ResponseEntity<InventoryReportResponse> stockDetails(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate fromDate,

            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate toDate) {
        return ResponseEntity.ok(
                inventoryReportService.stockDetails(fromDate, toDate)
        );
    }

    @GetMapping("/item-details/{productId}")
    public ResponseEntity<InventoryReportResponse> itemDetails(
            @PathVariable Long productId) {

        return ResponseEntity.ok(
                inventoryReportService.itemDetails(productId)
        );
    }

    @GetMapping("/low-stock")
    public ResponseEntity<InventoryReportResponse> lowStock() {
        return ResponseEntity.ok(
                inventoryReportService.lowStock()
        );
    }

    @GetMapping("/item-party")
    public ResponseEntity<InventoryReportResponse> itemParty(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate fromDate,

            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate toDate) {

        return ResponseEntity.ok(
                inventoryReportService.itemParty(fromDate, toDate)
        );
    }

    @GetMapping("/item-profit-loss")
    public ResponseEntity<InventoryReportResponse> itemProfitLoss(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate fromDate,

            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate toDate) {

        return ResponseEntity.ok(
                inventoryReportService.itemProfitLoss(fromDate, toDate)
        );
    }

    @GetMapping("/category-profit-loss")
    public ResponseEntity<InventoryReportResponse> categoryProfitLoss(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate fromDate,

            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate toDate) {

        return ResponseEntity.ok(
                inventoryReportService.categoryProfitLoss(fromDate, toDate)
        );
    }

    @GetMapping("/category-sales")
    public ResponseEntity<InventoryReportResponse> salesByCategory(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate fromDate,

            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate toDate) {

        return ResponseEntity.ok(
                inventoryReportService.salesByCategory(fromDate, toDate)
        );
    }

    @GetMapping("/category-purchases")
    public ResponseEntity<InventoryReportResponse> purchasesByCategory(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate fromDate,

            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate toDate) {

        return ResponseEntity.ok(
                inventoryReportService.purchasesByCategory(fromDate, toDate)
        );
    }

    @GetMapping("/category-stock")
    public ResponseEntity<InventoryReportResponse> stockByCategory() {
        return ResponseEntity.ok(
                inventoryReportService.stockByCategory()
        );
    }

    @GetMapping("/item-discounts")
    public ResponseEntity<InventoryReportResponse> itemDiscounts(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate fromDate,

            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate toDate) {

        return ResponseEntity.ok(
                inventoryReportService.itemDiscounts(fromDate, toDate)
        );
    }
}