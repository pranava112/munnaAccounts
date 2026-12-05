package com.vpm.Accounts.Repository.GST;
import org.springframework.data.jpa.repository.JpaRepository;
import com.vpm.Accounts.Entity.GST.TaxRate;
import java.util.List;
public interface TaxRateRepository extends JpaRepository<TaxRate,Long>{List<TaxRate> findAllByTenantId(Long tenantId);}
