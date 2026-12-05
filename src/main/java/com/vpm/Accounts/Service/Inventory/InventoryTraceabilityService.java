package com.vpm.Accounts.Service.Inventory;

import com.vpm.Accounts.Entity.InventoryAlert;
import com.vpm.Accounts.Entity.Product;
import com.vpm.Accounts.Entity.ProductBatch;
import com.vpm.Accounts.Entity.ProductSerialNumber;
import com.vpm.Accounts.Entity.UnitConversion;
import com.vpm.Accounts.Entity.Units;
import com.vpm.Accounts.Entity.Warehouse;
import com.vpm.Accounts.Repository.InventoryAlertRepository;
import com.vpm.Accounts.Repository.ProductBatchRepository;
import com.vpm.Accounts.Repository.ProductRepository;
import com.vpm.Accounts.Repository.ProductSerialNumberRepository;
import com.vpm.Accounts.Repository.UnitConversionRepository;
import com.vpm.Accounts.Repository.UnitsRepository;
import com.vpm.Accounts.Repository.WarehouseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

@Service
@Transactional
public class InventoryTraceabilityService {
    private static final Set<String> SERIAL_STATUSES =
            Set.of("IN_STOCK", "RESERVED", "SOLD", "RETURNED", "DEFECTIVE");

    private final ProductBatchRepository batchRepository;
    private final ProductSerialNumberRepository serialRepository;
    private final UnitConversionRepository conversionRepository;
    private final InventoryAlertRepository alertRepository;
    private final ProductRepository productRepository;
    private final WarehouseRepository warehouseRepository;
    private final UnitsRepository unitsRepository;

    public InventoryTraceabilityService(
            ProductBatchRepository batchRepository,
            ProductSerialNumberRepository serialRepository,
            UnitConversionRepository conversionRepository,
            InventoryAlertRepository alertRepository,
            ProductRepository productRepository,
            WarehouseRepository warehouseRepository,
            UnitsRepository unitsRepository) {
        this.batchRepository = batchRepository;
        this.serialRepository = serialRepository;
        this.conversionRepository = conversionRepository;
        this.alertRepository = alertRepository;
        this.productRepository = productRepository;
        this.warehouseRepository = warehouseRepository;
        this.unitsRepository = unitsRepository;
    }

    public ProductBatch createBatch(
            Long productId, Long warehouseId, String batchNumber,
            LocalDate manufacturingDate, LocalDate expiryDate, BigDecimal quantity,
            BigDecimal mrp, BigDecimal costPrice) {
        if (batchNumber == null || batchNumber.isBlank()) {
            throw new IllegalArgumentException("Batch number is required");
        }
        if (quantity == null || quantity.signum() < 0) {
            throw new IllegalArgumentException("Batch quantity cannot be negative");
        }
        if (manufacturingDate != null && expiryDate != null && expiryDate.isBefore(manufacturingDate)) {
            throw new IllegalArgumentException("Expiry date cannot be before manufacturing date");
        }
        Product product = product(productId);
        Warehouse warehouse = warehouse(warehouseId);
        if (batchRepository.existsByProduct_IdAndWarehouse_IdAndBatchNumberIgnoreCase(
                productId, warehouse.getId(), batchNumber.trim())) {
            throw new IllegalArgumentException("Batch number already exists for this product and warehouse");
        }
        ProductBatch batch = new ProductBatch();
        batch.setProduct(product);
        batch.setWarehouse(warehouse);
        batch.setBatchNumber(batchNumber.trim());
        batch.setManufacturingDate(manufacturingDate);
        batch.setExpiryDate(expiryDate);
        batch.setAvailableQuantity(quantity);
        batch.setMrp(mrp);
        batch.setCostPrice(costPrice);
        return batchRepository.save(batch);
    }

    public List<ProductBatch> expiringBatches(int withinDays) {
        if (withinDays < 0 || withinDays > 3650) {
            throw new IllegalArgumentException("Expiry alert days must be between 0 and 3650");
        }
        return batchRepository.findAllByExpiryDateIsNotNullAndExpiryDateLessThanEqualAndAvailableQuantityGreaterThan(
                LocalDate.now().plusDays(withinDays), BigDecimal.ZERO);
    }

    public ProductSerialNumber registerSerial(
            Long productId, Long warehouseId, Long batchId, String serialNumber, String status) {
        if (serialNumber == null || serialNumber.isBlank()) {
            throw new IllegalArgumentException("Serial number is required");
        }
        String normalizedStatus = normalizeStatus(status == null ? "IN_STOCK" : status);
        if (serialRepository.findBySerialNumberIgnoreCase(serialNumber.trim()).isPresent()) {
            throw new IllegalArgumentException("Serial number already exists");
        }
        ProductSerialNumber serial = new ProductSerialNumber();
        serial.setProduct(product(productId));
        serial.setWarehouse(warehouse(warehouseId));
        serial.setSerialNumber(serialNumber.trim());
        serial.setStatus(normalizedStatus);
        if (batchId != null) {
            ProductBatch batch = batchRepository.findById(batchId)
                    .orElseThrow(() -> new IllegalArgumentException("Product batch not found: " + batchId));
            if (!productId.equals(batch.getProduct().getId())) {
                throw new IllegalArgumentException("Serial batch belongs to another product");
            }
            if (!batch.getWarehouse().getId().equals(serial.getWarehouse().getId())) {
                throw new IllegalArgumentException("Serial batch belongs to another warehouse");
            }
            serial.setBatch(batch);
        }
        return serialRepository.save(serial);
    }

    public ProductSerialNumber updateSerialStatus(Long id, String status) {
        ProductSerialNumber serial = serialRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Serial number not found: " + id));
        String nextStatus = normalizeStatus(status);
        if (!isAllowedSerialTransition(serial.getStatus(), nextStatus)) {
            throw new IllegalArgumentException(
                    "Serial status cannot change from " + serial.getStatus() + " to " + nextStatus);
        }
        serial.setStatus(nextStatus);
        return serialRepository.save(serial);
    }

    public List<ProductSerialNumber> serials(Long productId, String status) {
        if (productId == null) {
            throw new IllegalArgumentException("Product ID is required");
        }
        if (status == null || status.isBlank()) {
            return serialRepository.findAllByProduct_IdAndStatus(productId, "IN_STOCK");
        }
        String normalized = normalizeStatus(status);
        return serialRepository.findAllByProduct_IdAndStatus(productId, normalized);
    }

    public UnitConversion createConversion(
            Long productId, Long fromUnitId, Long toUnitId, BigDecimal factor) {
        if (factor == null || factor.signum() <= 0) {
            throw new IllegalArgumentException("Conversion factor must be greater than zero");
        }
        if (fromUnitId == null || toUnitId == null || fromUnitId.equals(toUnitId)) {
            throw new IllegalArgumentException("Select two different units");
        }
        if (conversionRepository.existsByProduct_IdAndFromUnit_IdAndToUnit_Id(
                productId, fromUnitId, toUnitId)) {
            throw new IllegalArgumentException("This unit conversion already exists");
        }
        UnitConversion conversion = new UnitConversion();
        conversion.setProduct(product(productId));
        conversion.setFromUnit(unit(fromUnitId));
        conversion.setToUnit(unit(toUnitId));
        conversion.setConversionFactor(factor);
        return conversionRepository.save(conversion);
    }

    public List<UnitConversion> conversions(Long productId) {
        product(productId);
        return conversionRepository.findAllByProduct_Id(productId);
    }

    public List<InventoryAlert> openAlerts() {
        return alertRepository.findAllByStatusOrderByCreatedAtDesc("OPEN");
    }

    private Product product(Long id) {
        if (id == null) throw new IllegalArgumentException("Product is required");
        return productRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + id));
    }

    private Warehouse warehouse(Long id) {
        if (id == null) throw new IllegalArgumentException("Warehouse is required");
        return warehouseRepository.findById(id)
                .filter(Warehouse::isActive)
                .orElseThrow(() -> new IllegalArgumentException("Warehouse not found or inactive: " + id));
    }

    private Units unit(Long id) {
        return unitsRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Unit not found: " + id));
    }

    private String normalizeStatus(String status) {
        String normalized = status == null ? "" : status.trim().toUpperCase();
        if (!SERIAL_STATUSES.contains(normalized)) {
            throw new IllegalArgumentException("Unsupported serial status: " + status);
        }
        return normalized;
    }

    private boolean isAllowedSerialTransition(String current, String next) {
        if (current.equals(next)) return true;
        return switch (current) {
            case "IN_STOCK" -> Set.of("RESERVED", "SOLD", "DEFECTIVE").contains(next);
            case "RESERVED" -> Set.of("IN_STOCK", "SOLD", "DEFECTIVE").contains(next);
            case "SOLD" -> "RETURNED".equals(next);
            case "RETURNED" -> Set.of("IN_STOCK", "DEFECTIVE").contains(next);
            default -> false;
        };
    }
}
