package com.vpm.Accounts.Repository.GST;

import com.vpm.Accounts.Entity.GST.TaxSlab;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface TaxSlabRepository extends JpaRepository<TaxSlab, Long> {
    List<TaxSlab> findByTaxYearAndEntityTypeAndRegimeOrderByLowerLimitAsc(String taxYear, String entityType, String regime);
}