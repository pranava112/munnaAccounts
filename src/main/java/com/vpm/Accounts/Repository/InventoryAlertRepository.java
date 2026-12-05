package com.vpm.Accounts.Repository;

import com.vpm.Accounts.Entity.InventoryAlert;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface InventoryAlertRepository extends JpaRepository<InventoryAlert, Long> {
    Optional<InventoryAlert> findFirstByProduct_IdAndStatus(Long productId, String status);
    List<InventoryAlert> findAllByStatusOrderByCreatedAtDesc(String status);
}
