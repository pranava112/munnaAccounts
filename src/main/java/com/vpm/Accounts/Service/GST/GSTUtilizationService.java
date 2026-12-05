package com.vpm.Accounts.Service.GST;
import org.springframework.stereotype.Service;
import com.vpm.Accounts.DTO.GST.ReportDtos.TaxAmounts;
import java.math.BigDecimal;
import java.util.*;
import static com.vpm.Accounts.Service.GST.GSTReportDataService.*;

/** Head-wise estimate. Reverse-charge tax is cash-only. No CGST/SGST cross-use. */
@Service
public class GSTUtilizationService {
    public record Utilization(Map<String,BigDecimal> liability, Map<String,Map<String,BigDecimal>> creditUsed,
            Map<String,BigDecimal> cashRequired, Map<String,BigDecimal> creditRemaining) {}
    public Utilization calculate(TaxAmounts output,TaxAmounts credit,TaxAmounts rcm) {
        Map<String,BigDecimal> due=heads(output), balance=heads(credit),cash=heads(rcm);
        // A negative net ITC adjustment is a reversal payable, not credit that can be discarded.
        balance.forEach((h,v)-> { if(v.signum()<0) due.merge(h,v.negate(),BigDecimal::add); });
        due.replaceAll((h,v)->v.max(BigDecimal.ZERO)); balance.replaceAll((h,v)->v.max(BigDecimal.ZERO));
        Map<String,Map<String,BigDecimal>> used=new LinkedHashMap<>();
        for(String h:List.of("igst","cgst","sgst","cess")) used.put(h,new LinkedHashMap<>());
        use("igst","igst",due,balance,used);
        // Exhaust IGST credit before CGST/SGST credit, as required by rule 88A.
        use("igst","cgst",due,balance,used); use("igst","sgst",due,balance,used);
        use("cgst","cgst",due,balance,used); use("sgst","sgst",due,balance,used);
        use("cgst","igst",due,balance,used); use("sgst","igst",due,balance,used);
        use("cess","cess",due,balance,used);
        due.forEach((h,v)->cash.merge(h,v,BigDecimal::add));
        return new Utilization(heads(add(output,rcm)),used,cash,balance);
    }
    private void use(String source,String target,Map<String,BigDecimal> due,Map<String,BigDecimal> bal,
            Map<String,Map<String,BigDecimal>> used) {
        BigDecimal amount=bal.get(source).min(due.get(target));
        used.get(source).put(target,amount);bal.put(source,bal.get(source).subtract(amount));due.put(target,due.get(target).subtract(amount));
    }
    public static Map<String,BigDecimal> heads(TaxAmounts a) {
        Map<String,BigDecimal> r=new LinkedHashMap<>();r.put("igst",n(a.igst()));r.put("cgst",n(a.cgst()));r.put("sgst",n(a.sgst()));r.put("cess",n(a.cess()));return r;
    }
}
