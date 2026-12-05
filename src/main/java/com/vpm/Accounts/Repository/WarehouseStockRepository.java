package com.vpm.Accounts.Repository;

import com.vpm.Accounts.Entity.WarehouseStock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface WarehouseStockRepository extends JpaRepository<WarehouseStock, Long> {
    boolean existsByProduct_IdAndWarehouse_Id(Long productId, Long warehouseId);
    Optional<WarehouseStock> findByProduct_IdAndWarehouse_Id(Long productId, Long warehouseId);
    List<WarehouseStock> findAllByProduct_Id(Long productId);
    List<WarehouseStock> findAllByWarehouse_Id(Long warehouseId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from WarehouseStock s where s.product.id = :productId and s.warehouse.id = :warehouseId")
    Optional<WarehouseStock> lockByProductAndWarehouse(
            @Param("productId") Long productId, @Param("warehouseId") Long warehouseId);
}
