package com.vpm.Accounts.Repository;

import com.vpm.Accounts.Entity.Warehouse;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface WarehouseRepository extends JpaRepository<Warehouse, Long> {
    Optional<Warehouse> findFirstByDefaultWarehouseTrueAndActiveTrue();
    Optional<Warehouse> findFirstByCodeIgnoreCase(String code);
    List<Warehouse> findAllByActiveTrueOrderByDefaultWarehouseDescNameAsc();
}
