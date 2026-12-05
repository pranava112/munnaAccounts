package com.vpm.Accounts.Repository.GST;
import com.vpm.Accounts.Entity.GST.GSTStatementLine;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface GSTStatementLineRepository extends JpaRepository<GSTStatementLine,Long> {
    List<GSTStatementLine> findAllByTenantId(Long tenantId);
    Optional<GSTStatementLine> findByIdAndTenantId(Long id,Long tenantId);
}
