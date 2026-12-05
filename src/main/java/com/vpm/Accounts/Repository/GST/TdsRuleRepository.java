package com.vpm.Accounts.Repository.GST;

import com.vpm.Accounts.Entity.GST.TdsRule;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface TdsRuleRepository extends JpaRepository<TdsRule, Long> {
    List<TdsRule> findBySectionAndActiveTrue(String section);
    List<TdsRule> findByActiveTrueOrderBySectionAsc();
}