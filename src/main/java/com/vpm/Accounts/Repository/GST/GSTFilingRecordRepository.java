package com.vpm.Accounts.Repository.GST;
import com.vpm.Accounts.Entity.GST.GSTFilingRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface GSTFilingRecordRepository extends JpaRepository<GSTFilingRecord,Long> {
    List<GSTFilingRecord> findAllByTenantId(Long tenantId);
    Optional<GSTFilingRecord> findByIdAndTenantId(Long id,Long tenantId);
}
