package com.vpm.Accounts.Repository;

import com.vpm.Accounts.Entity.StockLedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StockLedgerEntryRepository extends JpaRepository<StockLedgerEntry, Long> {
    List<StockLedgerEntry> findAllByProduct_IdOrderByEntryDateAscIdAsc(Long productId);
    List<StockLedgerEntry> findAllByWarehouse_IdOrderByEntryDateAscIdAsc(Long warehouseId);
}
