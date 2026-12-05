package com.vpm.Accounts.Repository.GST;
import com.vpm.Accounts.Entity.GST.GSTPayment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface GSTPaymentRepository extends JpaRepository<GSTPayment,Long> {
    List<GSTPayment> findAllByTenantId(Long tenantId);
    Optional<GSTPayment> findByIdAndTenantId(Long id,Long tenantId);
}
