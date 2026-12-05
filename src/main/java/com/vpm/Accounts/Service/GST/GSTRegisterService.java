package com.vpm.Accounts.Service.GST;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vpm.Accounts.DTO.GST.ReportDtos.TaxAmounts;
import static com.vpm.Accounts.Service.GST.GSTReportDataService.add;
import static com.vpm.Accounts.Service.GST.GSTReportDataService.zero;


@Service
@Transactional(readOnly=true)
public class GSTRegisterService {
    private final GSTReportDataService data;
    public GSTRegisterService(GSTReportDataService data){this.data=data;}
    public record Row(String gstinUin,String partyName,String transactionType,String invoiceNo,LocalDate invoiceDate,
            BigDecimal invoiceValue,BigDecimal rate,BigDecimal cessRate,BigDecimal taxableValue,String reverseCharge,
            BigDecimal integratedTaxAmount,BigDecimal centralTaxAmount,BigDecimal stateUtTaxAmount,BigDecimal cessAmount,String placeOfSupply){}
    public record Totals(BigDecimal invoiceValue,BigDecimal taxableValue,BigDecimal integratedTaxAmount,
            BigDecimal centralTaxAmount,BigDecimal stateUtTaxAmount,BigDecimal cessAmount){}
    public record Report(String period,String gstin,String legalName,String tradeName,
            BigDecimal precedingFinancialYearTurnover,BigDecimal aprilToJune2017Turnover,List<Row> rows,Totals totals,String notice){}
    public Report get(LocalDate from,LocalDate to,Long registrationId,String direction){
        if(from==null || to==null || from.isAfter(to) || !YearMonth.from(from).equals(YearMonth.from(to)))
            throw new IllegalArgumentException("Select dates within one calendar month");
        var r=data.registration(registrationId);
        var entries=data.entries(from,to,r.getId()).stream().filter(e->direction.equals(e.direction())).toList();
        record Key(String document,LocalDate date,BigDecimal rate,BigDecimal cessRate,boolean adjustment){}
        Map<Key,TaxAmounts> groups=new LinkedHashMap<>();Map<Key,GSTReportDataService.Entry> details=new HashMap<>();
        Map<String,BigDecimal> documentValues=new HashMap<>();
        TaxAmounts total=zero();
        for(var e:entries){
            Key key=new Key(e.number(),e.date(),e.rate().stripTrailingZeros(),e.cessRate().stripTrailingZeros(),e.adjustment());
            groups.merge(key,e.amounts(),GSTReportDataService::add);details.putIfAbsent(key,e);
            documentValues.merge(e.number()+"|"+e.date()+"|"+e.adjustment(),e.amounts().taxable().add(e.amounts().totalTax()),BigDecimal::add);
            total=add(total,e.amounts());
        }
        List<Row> rows=new ArrayList<>();
        groups.forEach((k,a)->{var e=details.get(k);rows.add(new Row(e.partyGstin(),e.partyName(),direction+(e.adjustment()?"_NOTE":""),e.number(),e.date(),
                documentValues.get(e.number()+"|"+e.date()+"|"+e.adjustment()),e.rate(),e.cessRate(),a.taxable(),e.reverseCharge()?"Yes":"No",
                a.igst(),a.cgst(),a.sgst(),a.cess(),e.pos()));});
        rows.sort(Comparator.comparing(Row::invoiceDate).thenComparing(Row::invoiceNo));
        return new Report(YearMonth.from(from).toString(),r.getGstin(),r.getLegalName(),r.getTradeName(),null,null,rows,
                new Totals(total.taxable().add(total.totalTax()),total.taxable(),total.igst(),total.cgst(),total.sgst(),total.cess()),
                "Books register including confirmed adjustment notes by note date. Negative note rows reduce the original supply. Invoice values repeat across rates; totals count each document once. Purchase tax is not automatically eligible ITC.");
    }
}
