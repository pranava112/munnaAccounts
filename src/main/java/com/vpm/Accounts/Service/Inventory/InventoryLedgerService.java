package com.vpm.Accounts.Service.Inventory;

import com.vpm.Accounts.Entity.Product;
import com.vpm.Accounts.Entity.InventoryAlert;
import com.vpm.Accounts.Entity.StockLedgerEntry;
import com.vpm.Accounts.Entity.Warehouse;
import com.vpm.Accounts.Entity.WarehouseStock;
import com.vpm.Accounts.Enum.InventoryVoucherType;
import com.vpm.Accounts.Repository.ProductRepository;
import com.vpm.Accounts.Repository.InventoryAlertRepository;
import com.vpm.Accounts.Repository.StockLedgerEntryRepository;
import com.vpm.Accounts.Repository.WarehouseRepository;
import com.vpm.Accounts.Repository.WarehouseStockRepository;
import com.vpm.Accounts.security.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

@Service
@Transactional
public class InventoryLedgerService {
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final int SCALE = 4;

    private final WarehouseRepository warehouseRepository;
    private final WarehouseStockRepository warehouseStockRepository;
    private final StockLedgerEntryRepository ledgerRepository;
    private final ProductRepository productRepository;
    private final InventoryAlertRepository alertRepository;

    public InventoryLedgerService(
            WarehouseRepository warehouseRepository,
            WarehouseStockRepository warehouseStockRepository,
            StockLedgerEntryRepository ledgerRepository,
            ProductRepository productRepository,
            InventoryAlertRepository alertRepository) {
        this.warehouseRepository = warehouseRepository;
        this.warehouseStockRepository = warehouseStockRepository;
        this.ledgerRepository = ledgerRepository;
        this.productRepository = productRepository;
        this.alertRepository = alertRepository;
    }

    public List<Warehouse> warehouses() {
        seedLegacyBalances();
        return warehouseRepository.findAllByActiveTrueOrderByDefaultWarehouseDescNameAsc();
    }

    public Warehouse createWarehouse(String name, String code, String address) {
        seedLegacyBalances();
        if (name == null || name.isBlank() || code == null || code.isBlank()) {
            throw new IllegalArgumentException("Warehouse name and code are required");
        }
        String normalizedCode = code.trim().toUpperCase();
        if (warehouseRepository.findFirstByCodeIgnoreCase(normalizedCode).isPresent()) {
            throw new IllegalArgumentException("Warehouse code already exists");
        }
        Warehouse warehouse = new Warehouse();
        warehouse.setName(name.trim());
        warehouse.setCode(normalizedCode);
        warehouse.setAddress(address == null || address.isBlank() ? null : address.trim());
        warehouse.setDefaultWarehouse(false);
        return warehouseRepository.save(warehouse);
    }

    public Warehouse defaultWarehouse() {
        seedLegacyBalances();
        return warehouseRepository.findFirstByDefaultWarehouseTrueAndActiveTrue()
                .orElseThrow(() -> new IllegalStateException("Default warehouse initialization failed"));
    }

    public void initialize() {
        seedLegacyBalances();
    }

    public void postExistingTransactionMovement(
            Long productId, BigDecimal quantity, BigDecimal unitCost, boolean inbound,
            InventoryVoucherType voucherType, String voucherNumber, String note) {
        seedLegacyBalances();
        if (quantity == null || quantity.signum() <= 0) return;
        Product product = product(productId);
        Warehouse warehouse = warehouse(null);
        WarehouseStock stock = lockedStock(product, warehouse);
        BigDecimal movementQuantity = scale(quantity);
        BigDecimal movementUnitCost = scale(unitCost == null ? stock.getAverageUnitCost() : unitCost);
        if (inbound) {
            BigDecimal nextQuantity = stock.getQuantity().add(movementQuantity);
            BigDecimal nextValue = stock.getStockValue().add(movementQuantity.multiply(movementUnitCost));
            stock.setQuantity(nextQuantity);
            stock.setStockValue(nextValue);
            stock.setAverageUnitCost(nextValue.divide(nextQuantity, SCALE, RoundingMode.HALF_UP));
            ledger(product, warehouse, voucherType, voucherNumber,
                    movementQuantity, ZERO, movementUnitCost,
                    movementQuantity.multiply(movementUnitCost), nextQuantity, nextValue, note);
        } else {
            if (stock.getQuantity().compareTo(movementQuantity) < 0) {
                throw new IllegalArgumentException("Transaction would make warehouse stock negative");
            }
            movementUnitCost = voucherType == InventoryVoucherType.RETURN_OUT && unitCost != null
                    ? scale(unitCost) : stock.getAverageUnitCost();
            BigDecimal movementValue = movementQuantity.multiply(movementUnitCost);
            BigDecimal nextQuantity = stock.getQuantity().subtract(movementQuantity);
            BigDecimal nextValue = stock.getStockValue().subtract(movementValue).max(ZERO);
            stock.setQuantity(nextQuantity);
            stock.setStockValue(nextValue);
            if (nextQuantity.signum() == 0) stock.setAverageUnitCost(ZERO);
            ledger(product, warehouse, voucherType, voucherNumber,
                    ZERO, movementQuantity, movementUnitCost,
                    movementValue, nextQuantity, nextValue, note);
        }
        warehouseStockRepository.save(stock);
        refreshAlert(product);
    }

    public List<InventoryLedgerResponse.LedgerEntry> ledger(Long productId, Long warehouseId) {
        seedLegacyBalances();
        List<StockLedgerEntry> entries;
        if (productId != null) {
            entries = ledgerRepository.findAllByProduct_IdOrderByEntryDateAscIdAsc(productId)
                    .stream().filter(e -> warehouseId == null || warehouseId.equals(e.getWarehouse().getId()))
                    .toList();
        } else if (warehouseId != null) {
            entries = ledgerRepository.findAllByWarehouse_IdOrderByEntryDateAscIdAsc(warehouseId);
        } else {
            entries = ledgerRepository.findAll();
        }
        return entries.stream().map(InventoryLedgerResponse.LedgerEntry::from).toList();
    }

    public List<InventoryLedgerResponse.WarehouseBalance> stocks(Long warehouseId) {
        seedLegacyBalances();
        List<WarehouseStock> balances = warehouseId == null
                ? warehouseStockRepository.findAll()
                : warehouseStockRepository.findAllByWarehouse_Id(warehouseId);
        return balances.stream().map(InventoryLedgerResponse.WarehouseBalance::from).toList();
    }

    public InventoryLedgerResponse.LedgerEntry adjust(
            Long productId, Long warehouseId, String direction,
            BigDecimal requestedQuantity, BigDecimal requestedUnitCost, String note) {
        seedLegacyBalances();
        if (requestedQuantity == null || requestedQuantity.signum() <= 0) {
            throw new IllegalArgumentException("Adjustment quantity must be greater than zero");
        }
        boolean inbound;
        if ("IN".equalsIgnoreCase(direction)) {
            inbound = true;
        } else if ("OUT".equalsIgnoreCase(direction)) {
            inbound = false;
        } else {
            throw new IllegalArgumentException("Adjustment direction must be IN or OUT");
        }

        Product product = product(productId);
        Warehouse warehouse = warehouse(warehouseId);
        WarehouseStock stock = lockedStock(product, warehouse);
        BigDecimal quantity = scale(requestedQuantity);
        BigDecimal unitCost = requestedUnitCost == null
                ? stock.getAverageUnitCost() : scale(requestedUnitCost);
        if (unitCost.signum() < 0) {
            throw new IllegalArgumentException("Unit cost cannot be negative");
        }
        if (!inbound && stock.getQuantity().compareTo(quantity) < 0) {
            throw new IllegalArgumentException("Adjustment would make warehouse stock negative");
        }

        BigDecimal newQuantity;
        BigDecimal newValue;
        if (inbound) {
            newQuantity = stock.getQuantity().add(quantity);
            newValue = stock.getStockValue().add(quantity.multiply(unitCost));
            stock.setAverageUnitCost(newValue.divide(newQuantity, SCALE, RoundingMode.HALF_UP));
        } else {
            BigDecimal movementValue = quantity.multiply(stock.getAverageUnitCost());
            newQuantity = stock.getQuantity().subtract(quantity);
            newValue = stock.getStockValue().subtract(movementValue).max(ZERO);
            unitCost = stock.getAverageUnitCost();
            if (newQuantity.signum() == 0) stock.setAverageUnitCost(ZERO);
        }
        stock.setQuantity(newQuantity);
        stock.setStockValue(newValue);
        warehouseStockRepository.save(stock);
        updateProductTotal(product);
        return InventoryLedgerResponse.LedgerEntry.from(ledger(product, warehouse,
                inbound ? InventoryVoucherType.ADJUSTMENT_IN : InventoryVoucherType.ADJUSTMENT_OUT,
                "ADJ-" + TenantContext.require() + "-" + System.nanoTime(),
                inbound ? quantity : ZERO, inbound ? ZERO : quantity,
                unitCost, quantity.multiply(unitCost), newQuantity, newValue, note));
    }

    public List<InventoryLedgerResponse.LedgerEntry> transfer(
            Long productId, Long sourceWarehouseId, Long targetWarehouseId,
            BigDecimal requestedQuantity, String reference, String note) {
        seedLegacyBalances();
        if (requestedQuantity == null || requestedQuantity.signum() <= 0) {
            throw new IllegalArgumentException("Transfer quantity must be greater than zero");
        }
        if (sourceWarehouseId == null || sourceWarehouseId.equals(targetWarehouseId)) {
            throw new IllegalArgumentException("Select two different warehouses");
        }

        Product product = product(productId);
        Warehouse source = warehouse(sourceWarehouseId);
        Warehouse target = warehouse(targetWarehouseId);
        WarehouseStock sourceStock;
        WarehouseStock targetStock;
        if (sourceWarehouseId < targetWarehouseId) {
            sourceStock = lockedStock(product, source);
            targetStock = lockedStock(product, target);
        } else {
            targetStock = lockedStock(product, target);
            sourceStock = lockedStock(product, source);
        }
        BigDecimal quantity = scale(requestedQuantity);
        if (sourceStock.getQuantity().compareTo(quantity) < 0) {
            throw new IllegalArgumentException("Transfer quantity exceeds source warehouse stock");
        }

        BigDecimal unitCost = sourceStock.getAverageUnitCost();
        BigDecimal movementValue = quantity.multiply(unitCost);
        BigDecimal sourceQuantity = sourceStock.getQuantity().subtract(quantity);
        BigDecimal sourceValue = sourceStock.getStockValue().subtract(movementValue).max(ZERO);
        sourceStock.setQuantity(sourceQuantity);
        sourceStock.setStockValue(sourceValue);
        if (sourceQuantity.signum() == 0) sourceStock.setAverageUnitCost(ZERO);

        BigDecimal targetQuantity = targetStock.getQuantity().add(quantity);
        BigDecimal targetValue = targetStock.getStockValue().add(movementValue);
        targetStock.setQuantity(targetQuantity);
        targetStock.setStockValue(targetValue);
        targetStock.setAverageUnitCost(targetValue.divide(targetQuantity, SCALE, RoundingMode.HALF_UP));
        warehouseStockRepository.saveAll(List.of(sourceStock, targetStock));

        String voucher = reference == null || reference.isBlank()
                ? "TRF-" + TenantContext.require() + "-" + System.nanoTime()
                : reference.trim();
        StockLedgerEntry outbound = ledger(product, source, InventoryVoucherType.TRANSFER_OUT,
                voucher, ZERO, quantity, unitCost, movementValue, sourceQuantity, sourceValue, note);
        StockLedgerEntry inbound = ledger(product, target, InventoryVoucherType.TRANSFER_IN,
                voucher, quantity, ZERO, unitCost, movementValue, targetQuantity, targetValue, note);
        return List.of(
                InventoryLedgerResponse.LedgerEntry.from(outbound),
                InventoryLedgerResponse.LedgerEntry.from(inbound));
    }

    private void seedLegacyBalances() {
        Warehouse warehouse = warehouseRepository.findFirstByDefaultWarehouseTrueAndActiveTrue()
                .orElseGet(() -> {
                    Warehouse created = new Warehouse();
                    created.setName("Main Warehouse");
                    created.setCode("MAIN");
                    created.setDefaultWarehouse(true);
                    return warehouseRepository.save(created);
                });

        for (Product product : productRepository.findAll()) {
            if (warehouseStockRepository.existsByProduct_IdAndWarehouse_Id(product.getId(), warehouse.getId())) {
                continue;
            }
            BigDecimal quantity = scale(n(product.getCurrentStockQuantity()));
            BigDecimal unitCost = scale(productCost(product));
            BigDecimal value = quantity.multiply(unitCost);
            WarehouseStock stock = new WarehouseStock();
            stock.setProduct(product);
            stock.setWarehouse(warehouse);
            stock.setQuantity(quantity);
            stock.setAverageUnitCost(unitCost);
            stock.setStockValue(value);
            warehouseStockRepository.save(stock);
            ledger(product, warehouse, InventoryVoucherType.OPENING,
                    "OPENING-" + product.getId(), quantity, ZERO, unitCost, value, quantity, value,
                    "Opening balance at inventory-ledger initialization");
            refreshAlert(product);
        }
    }

    private void refreshAlert(Product product) {
        BigDecimal current = n(product.getCurrentStockQuantity());
        BigDecimal reorder = n(product.getReorderLevel());
        InventoryAlert open = alertRepository.findFirstByProduct_IdAndStatus(product.getId(), "OPEN")
                .orElse(null);
        if (current.signum() <= 0 || (reorder.signum() > 0 && current.compareTo(reorder) <= 0)) {
            if (open == null) {
                open = new InventoryAlert();
                open.setProduct(product);
                open.setStatus("OPEN");
            }
            open.setAlertType(current.signum() <= 0 ? "OUT_OF_STOCK" : "LOW_STOCK");
            alertRepository.save(open);
        } else if (open != null) {
            open.setStatus("RESOLVED");
            alertRepository.save(open);
        }
    }

    private WarehouseStock lockedStock(Product product, Warehouse warehouse) {
        return warehouseStockRepository.lockByProductAndWarehouse(product.getId(), warehouse.getId())
                .orElseGet(() -> {
                    WarehouseStock stock = new WarehouseStock();
                    stock.setProduct(product);
                    stock.setWarehouse(warehouse);
                    stock.setQuantity(ZERO);
                    stock.setAverageUnitCost(ZERO);
                    stock.setStockValue(ZERO);
                    return warehouseStockRepository.save(stock);
                });
    }

    private void updateProductTotal(Product product) {
        BigDecimal total = warehouseStockRepository.findAllByProduct_Id(product.getId()).stream()
                .map(WarehouseStock::getQuantity).reduce(ZERO, BigDecimal::add);
        product.setCurrentStockQuantity(total);
        productRepository.save(product);
        refreshAlert(product);
    }

    private StockLedgerEntry ledger(
            Product product, Warehouse warehouse, InventoryVoucherType type, String voucher,
            BigDecimal inQuantity, BigDecimal outQuantity, BigDecimal unitCost,
            BigDecimal movementValue, BigDecimal runningQuantity, BigDecimal runningValue, String note) {
        StockLedgerEntry entry = new StockLedgerEntry();
        entry.setEntryDate(LocalDate.now());
        entry.setProduct(product);
        entry.setWarehouse(warehouse);
        entry.setVoucherType(type);
        entry.setVoucherNumber(voucher);
        entry.setInQuantity(scale(inQuantity));
        entry.setOutQuantity(scale(outQuantity));
        entry.setUnitCost(scale(unitCost));
        entry.setMovementValue(scale(movementValue));
        entry.setRunningQuantity(scale(runningQuantity));
        entry.setRunningValue(scale(runningValue));
        entry.setNote(note);
        return ledgerRepository.save(entry);
    }

    private Product product(Long id) {
        if (id == null) throw new IllegalArgumentException("Product is required");
        return productRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + id));
    }

    private Warehouse warehouse(Long id) {
        if (id == null) return defaultWarehouse();
        return warehouseRepository.findById(id)
                .filter(Warehouse::isActive)
                .orElseThrow(() -> new IllegalArgumentException("Warehouse not found or inactive: " + id));
    }

    private BigDecimal productCost(Product product) {
        if (product.getCostPrice() != null && product.getCostPrice().signum() > 0) {
            return product.getCostPrice();
        }
        return n(product.getPurchasePrice());
    }

    private BigDecimal n(BigDecimal value) {
        return value == null ? ZERO : value;
    }

    private BigDecimal scale(BigDecimal value) {
        return n(value).setScale(SCALE, RoundingMode.HALF_UP);
    }
}
