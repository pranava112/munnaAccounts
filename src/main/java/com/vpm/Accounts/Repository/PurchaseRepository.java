package com.vpm.Accounts.Repository;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import com.vpm.Accounts.Entity.Purchase;

public interface PurchaseRepository extends JpaRepository<Purchase, Long> {
	Optional<Purchase> findByVoucherNumber(String voucherNumber);

	boolean existsByItems_Product_Id(Long productId);

	List<Purchase> findDistinctByItems_Product_Id(Long productId);
	
	Optional<Purchase> findFirstByVoucherNumber(String voucherNumber);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select b from Purchase b where b.id = :id")
    Optional<Purchase> findForSettlement(@org.springframework.data.repository.query.Param("id") Long id);

    @org.springframework.data.jpa.repository.Query("select i from PurchaseItem i where i.product.id = :productId and i.purchase.date <= :date")
    List<com.vpm.Accounts.Entity.PurchaseItem> findCostHistory(
        @org.springframework.data.repository.query.Param("productId") Long productId,
        @org.springframework.data.repository.query.Param("date") java.time.LocalDate date);
}