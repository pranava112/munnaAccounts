package com.vpm.Accounts.Service.GST;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.vpm.Accounts.Entity.GST.TaxRate;
import com.vpm.Accounts.Repository.GST.TaxRateRepository;
import com.vpm.Accounts.security.TenantContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
@Service
@Transactional(readOnly=true)
public class TaxRateService {
    private final TaxRateRepository rates;
    private final GSTReportDataService data;
    public TaxRateService(TaxRateRepository rates,GSTReportDataService data){this.rates=rates;this.data=data;}
    public List<TaxRate> list(){data.enabled();return rates.findAllByTenantId(TenantContext.require());}
    public Optional<TaxRate> effective(String code,LocalDate date){
        var candidates=list().stream().filter(r->r.isActive() && Objects.equals(code,r.getHsnSacCode())
            && !date.isBefore(r.getEffectiveFrom()) && (r.getEffectiveTo()==null || !date.isAfter(r.getEffectiveTo()))).toList();
        if(candidates.size()>1)throw new IllegalStateException("Overlapping tax rates for "+code);return candidates.stream().findFirst();
    }
    @Transactional public TaxRate create(TaxRate input){
        if(input==null || input.getHsnSacCode()==null || !input.getHsnSacCode().matches("\\d{4,8}") || input.getEffectiveFrom()==null
            || input.getRate()==null || input.getRate().signum()<0 || input.getRate().compareTo(new BigDecimal("100"))>0
            || input.getCessRate()==null || input.getCessRate().signum()<0 || input.getCessRate().compareTo(new BigDecimal("100"))>0
            || (input.getEffectiveTo()!=null && input.getEffectiveTo().isBefore(input.getEffectiveFrom())))throw new IllegalArgumentException("Enter a valid code, rates and effective dates");
        for(var existing:list())if(existing.isActive() && input.getHsnSacCode().equals(existing.getHsnSacCode())
            && (existing.getEffectiveTo()==null || !input.getEffectiveFrom().isAfter(existing.getEffectiveTo()))
            && (input.getEffectiveTo()==null || !existing.getEffectiveFrom().isAfter(input.getEffectiveTo())))throw new IllegalArgumentException("Effective dates overlap an existing rate");
        TaxRate row=new TaxRate();row.setName(input.getName());row.setHsnSacCode(input.getHsnSacCode());row.setRate(input.getRate());row.setCessRate(input.getCessRate());
        row.setEffectiveFrom(input.getEffectiveFrom());row.setEffectiveTo(input.getEffectiveTo());row.setActive(true);return rates.save(row);
    }
}
