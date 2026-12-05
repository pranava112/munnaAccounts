package com.vpm.Accounts.Repository;

import com.vpm.Accounts.Entity.UnitConversion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface UnitConversionRepository extends JpaRepository<UnitConversion, Long> {
    List<UnitConversion> findAllByProduct_Id(Long productId);
    boolean existsByProduct_IdAndFromUnit_IdAndToUnit_Id(
            Long productId, Long fromUnitId, Long toUnitId);
}
