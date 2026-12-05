package com.vpm.Accounts.Repository;

import com.vpm.Accounts.Entity.ProductBatch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface ProductBatchRepository extends JpaRepository<ProductBatch, Long> {
    boolean existsByProduct_IdAndWarehouse_IdAndBatchNumberIgnoreCase(
            Long productId, Long warehouseId, String batchNumber);
    List<ProductBatch> findAllByExpiryDateIsNotNullAndExpiryDateLessThanEqualAndAvailableQuantityGreaterThan(
            LocalDate expiryDate, java.math.BigDecimal quantity);
}
