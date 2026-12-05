package com.vpm.Accounts.Repository.GST;
import com.vpm.Accounts.Entity.GST.GSTItcDecision;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface GSTItcDecisionRepository extends JpaRepository<GSTItcDecision,Long> {
    List<GSTItcDecision> findAllByTenantId(Long tenantId);
    Optional<GSTItcDecision> findByIdAndTenantId(Long id,Long tenantId);
}
