package com.vpm.Accounts.Repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;


import com.vpm.Accounts.Entity.Units;

public interface UnitsRepository extends JpaRepository<Units, Long> {

    Optional<Units> findByUnitNameIgnoreCase(String unitName);

    Optional<Units> findByUnitSymbolIgnoreCase(String unitSymbol);

    boolean existsByUnitNameIgnoreCase(String unitName);

    boolean existsByUnitSymbolIgnoreCase(String unitSymbol);

    boolean existsByUnitNameIgnoreCaseAndIdNot(
            String unitName, Long id);

    boolean existsByUnitSymbolIgnoreCaseAndIdNot(
            String unitSymbol, Long id);
}