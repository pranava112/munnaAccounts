package com.vpm.Accounts.Service.GST;
import com.vpm.Accounts.DTO.GST.ReportDtos.*;
import com.vpm.Accounts.Entity.GST.*;
import com.vpm.Accounts.Repository.GST.HsnSacCodeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.function.Predicate;
import static com.vpm.Accounts.Service.GST.GSTReportDataService.*;

@Service
@Transactional(readOnly = true)
public class GSTAdvancedReportService {
    private final GSTReportDataService data;
    private final HsnSacCodeRepository codes;
    private final GSTComplianceService compliance;
    public GSTAdvancedReportService(GSTReportDataService data,HsnSacCodeRepository codes,GSTComplianceService compliance) {
        this.data=data; this.codes=codes; this.compliance=compliance;
    }
    public List<TaxInvoice> invoices(LocalDate from,LocalDate to) { return invoices(from,to,null); }
    public List<TaxInvoice> invoices(LocalDate from,LocalDate to,Long registrationId) {
        return data.invoices(from,to,registrationId);
    }
    public GstSummary gstSummary(LocalDate from,LocalDate to) { return gstSummary(from,to,null); }
    public GstSummary gstSummary(LocalDate from,LocalDate to,Long registrationId) {
        TaxAmounts sales=zero(),purchases=zero(),sr=zero(),pr=zero();
        for(var e:data.entries(from,to,registrationId)) {
            if("SALES".equals(e.direction())) { if(e.adjustment()) sr=add(sr,scale(e.amounts(),BigDecimal.ONE.negate())); else sales=add(sales,e.amounts()); }
            else if("PURCHASE".equals(e.direction())) { if(e.adjustment()) pr=add(pr,scale(e.amounts(),BigDecimal.ONE.negate())); else purchases=add(purchases,e.amounts()); }
        }
        return new GstSummary(sales,purchases,sr,pr,add(sales,scale(sr,BigDecimal.ONE.negate())),
                add(purchases,scale(pr,BigDecimal.ONE.negate())),"BOOKS_WITH_CONFIRMED_NOTES");
    }
    public List<GroupRow> salesByCode(LocalDate from,LocalDate to,String type) { return salesByCode(from,to,type,null); }
    public List<GroupRow> salesByCode(LocalDate from,LocalDate to,String type,Long registrationId) {
        String normalizedType=type==null || type.isBlank()?"ALL":type.trim().toUpperCase(Locale.ROOT);
        if(!Set.of("ALL","HSN","SAC").contains(normalizedType))
            throw new IllegalArgumentException("Type must be ALL, HSN or SAC");
        Map<String,String> classifications=new HashMap<>();
        codes.findAllByActiveTrueOrderByCodeAsc().forEach(c -> classifications.put(c.getCode(),
                c.getType()==null?null:c.getType().name()));
        Map<String,TaxAmounts> sums=new TreeMap<>(); Map<String,BigDecimal> quantities=new HashMap<>(); Map<String,String> descriptions=new HashMap<>();
        for(var e:data.entries(from,to,registrationId)) {
            if(!"SALES".equals(e.direction())) continue;
            String sourceCode=e.code()==null || e.code().isBlank()?null:e.code().trim();
            String classification=sourceCode==null?null:classifications.get(sourceCode);
            if(!"ALL".equals(normalizedType)) {
                if(classification!=null && !normalizedType.equals(classification)) continue;
                if(classification==null && ("SAC".equals(normalizedType)
                        || (sourceCode!=null && sourceCode.startsWith("99") && "HSN".equals(normalizedType)))) continue;
            }
            String code=classification==null
                    ? (sourceCode==null?"UNCLASSIFIED":"UNCLASSIFIED ("+sourceCode+")")
                    : sourceCode;
            String key=code+" @ "+e.rate().stripTrailingZeros().toPlainString()+"%";
            sums.merge(key,e.amounts(),GSTReportDataService::add); quantities.merge(key,e.quantity(),BigDecimal::add);
            descriptions.putIfAbsent(key,e.description()==null?"":e.description());
        }
        return sums.entrySet().stream().map(e -> new GroupRow(e.getKey(),descriptions.get(e.getKey()),quantities.get(e.getKey()),e.getValue())).toList();
    }
    public List<RateRow> gstRateReport(LocalDate from,LocalDate to) {
        return gstRateReport(from,to,null);
    }
    public List<RateRow> gstRateReport(LocalDate from,LocalDate to,Long registrationId) {
        record Key(BigDecimal rate,String direction) {}
        Map<Key,TaxAmounts> sums=new LinkedHashMap<>();
        for(var e:data.entries(from,to,registrationId)) sums.merge(new Key(e.rate().stripTrailingZeros(),e.direction()),e.amounts(),GSTReportDataService::add);
        return sums.entrySet().stream().map(e -> new RateRow(e.getKey().rate(),e.getKey().direction(),e.getValue()))
                .sorted(Comparator.comparing(RateRow::gstRate).thenComparing(RateRow::transactionType)).toList();
    }
    public AnnualDraft annualDraft(int year) {
        return annualDraft(year, null);
    }
    public AnnualDraft annualDraft(int year, Long registrationId) {
        if(year<2017 || year>9998) throw new IllegalArgumentException("Invalid GST financial year");
        GSTRegistration registration=data.registration(registrationId);
        LocalDate from=LocalDate.of(year,4,1),to=LocalDate.of(year+1,3,31);
        List<GSTReportDataService.Entry> entries=data.entries(from,to,registration.getId());
        GstSummary summary=gstSummary(from,to,registration.getId());
        TaxAmounts b2c=sum(entries,e->"SALES".equals(e.direction()) && !e.adjustment()
                && "TAXABLE".equals(e.supplyType()) && (e.partyGstin()==null || e.partyGstin().isBlank()));
        TaxAmounts b2b=sum(entries,e->"SALES".equals(e.direction()) && !e.adjustment()
                && "TAXABLE".equals(e.supplyType()) && e.partyGstin()!=null && !e.partyGstin().isBlank());
        TaxAmounts zeroRated=sum(entries,e->"SALES".equals(e.direction()) && !e.adjustment()
                && "ZERO_RATED".equals(e.supplyType()));
        TaxAmounts rcm=sum(entries,e->"PURCHASE".equals(e.direction()) && !e.adjustment() && e.reverseCharge());
        TaxAmounts creditTaxable=sum(entries,e->"SALES".equals(e.direction()) && e.adjustment()
                && e.amounts().taxable().signum()<0 && Set.of("TAXABLE","ZERO_RATED").contains(e.supplyType()));
        TaxAmounts debitTaxable=sum(entries,e->"SALES".equals(e.direction()) && e.adjustment()
                && e.amounts().taxable().signum()>0 && Set.of("TAXABLE","ZERO_RATED").contains(e.supplyType()));
        TaxAmounts zeroRatedNoTax=sum(entries,e->"SALES".equals(e.direction()) && !e.adjustment()
                && "ZERO_RATED".equals(e.supplyType()) && e.amounts().totalTax().signum()==0);
        TaxAmounts outwardReverseCharge=sum(entries,e->"SALES".equals(e.direction()) && !e.adjustment() && e.reverseCharge());
        TaxAmounts exempt=sum(entries,e->"SALES".equals(e.direction()) && !e.adjustment() && "EXEMPT".equals(e.supplyType()));
        TaxAmounts nilRated=sum(entries,e->"SALES".equals(e.direction()) && !e.adjustment() && "NIL_RATED".equals(e.supplyType()));
        TaxAmounts nonGst=sum(entries,e->"SALES".equals(e.direction()) && !e.adjustment() && "NON_GST".equals(e.supplyType()));
        TaxAmounts creditNonTax=sum(entries,e->"SALES".equals(e.direction()) && e.adjustment()
                && e.amounts().taxable().signum()<0 && Set.of("ZERO_RATED","EXEMPT","NIL_RATED","NON_GST").contains(e.supplyType())
                && e.amounts().totalTax().signum()==0);
        TaxAmounts debitNonTax=sum(entries,e->"SALES".equals(e.direction()) && e.adjustment()
                && e.amounts().taxable().signum()>0 && Set.of("ZERO_RATED","EXEMPT","NIL_RATED","NON_GST").contains(e.supplyType())
                && e.amounts().totalTax().signum()==0);

        List<GSTReturn> declared=new ArrayList<>();
        List<GSTStatementLine> statements=new ArrayList<>();
        List<GSTPayment> payments=new ArrayList<>();
        TaxAmounts declaredInput=zero(),eligibleInput=zero(),statementInput=zero(),nextYearStatementInput=zero();
        BigDecimal declaredReversal=BigDecimal.ZERO,declaredPayable=BigDecimal.ZERO,declaredPaid=BigDecimal.ZERO;
        int monthsWithReturns=0,monthsWithStatements=0,monthsWithNextYearStatements=0;
        for(int month=0;month<12;month++){
            YearMonth period=YearMonth.of(year,4).plusMonths(month);
            List<GSTReturn> monthReturns=compliance.declaredReturns(period.toString(),registration.getId());
            declared.addAll(monthReturns);
            if(!monthReturns.isEmpty())monthsWithReturns++;
            for(GSTReturn record:monthReturns){
                declaredInput=add(declaredInput,new TaxAmounts(BigDecimal.ZERO,n(record.getInputCGST()),
                        n(record.getInputSGST()),n(record.getInputIGST()),n(record.getInputCess())));
                declaredReversal=declaredReversal.add(n(record.getItcReversal()));
                declaredPayable=declaredPayable.add(n(record.getTaxPayable()));
                declaredPaid=declaredPaid.add(n(record.getTaxPaid()));
            }
            List<GSTStatementLine> monthStatements=compliance.statementLines(period.toString(),registration.getId());
            statements.addAll(monthStatements);
            if(!monthStatements.isEmpty())monthsWithStatements++;
            statementInput=add(statementInput,sumStatementLines(monthStatements));
            eligibleInput=add(eligibleInput,amountsFromSection4(compliance.preparation(period.toString(),registration.getId())));
            payments.addAll(compliance.paymentList(period.toString(),registration.getId()));
        }
        for(int month=0;month<6;month++){
            YearMonth period=YearMonth.of(year+1,4).plusMonths(month);
            List<GSTStatementLine> nextStatements=compliance.statementLines(period.toString(),registration.getId());
            List<GSTStatementLine> relevant=nextStatements.stream()
                    .filter(line->!line.getInvoiceDate().isBefore(from) && !line.getInvoiceDate().isAfter(to)).toList();
            if(!relevant.isEmpty())monthsWithNextYearStatements++;
            nextYearStatementInput=add(nextYearStatementInput,sumStatementLines(relevant));
        }
        TaxAmounts combinedExemptAndNonGst=add(exempt,nonGst);
        List<AnnualTable> tables=buildAnnualTables(entries,b2c,b2b,zeroRated,rcm,creditTaxable,debitTaxable,
                zeroRatedNoTax,outwardReverseCharge,exempt,nilRated,nonGst,creditNonTax,debitNonTax,
                declared,declaredInput,eligibleInput,statementInput,nextYearStatementInput,declaredReversal,
                declaredPayable,declaredPaid,payments,monthsWithReturns,monthsWithStatements,monthsWithNextYearStatements,
                combinedExemptAndNonGst);
        List<String> warnings=List.of(
                "Tables show book values or locally recorded return evidence as identified; they do not replace values reconciled to filed GST returns.",
                "Zero-rated export/SEZ/payment classifications, advances, amendments, imports, ISD, composition supplies, refunds, demands, interest and late fee are not all stored in this application.",
                "Non-GST supplies remain a separate statutory Table 5 row. A combined exempt-plus-non-GST dashboard amount is shown only as a convenience, as requested.",
                "Tax payment records do not distinguish cash from ITC utilization by tax head. HSN/UQC reporting uses the saved invoice-line code or the product GST UQC; missing codes require review.",
                "Review all source documents and portal records before filing; this application does not submit GSTR-9 to GSTN.");
        return new AnnualDraft(year+"-"+(year+1),summary,warnings,"BOOKS_RECONCILIATION_REQUIRED",
                registration.getGstin(),registration.getLegalName(),registration.getId(),
                registration.getTradeName(),registration.getState(),registration.getStateCode(),tables);
    }

    private TaxAmounts sum(List<GSTReportDataService.Entry> entries,Predicate<GSTReportDataService.Entry> test){
        TaxAmounts total=zero();
        for(var entry:entries)if(test.test(entry))total=add(total,entry.amounts());
        return total;
    }

    private TaxAmounts sumStatementLines(List<GSTStatementLine> lines){
        TaxAmounts total=zero();
        for(var line:lines)total=add(total,new TaxAmounts(n(line.getTaxableAmount()),n(line.getCgst()),
                n(line.getSgst()),n(line.getIgst()),n(line.getCess())));
        return total;
    }

    private TaxAmounts amountsFromSection4(Map<String,Object> preparation){
        Object sectionValue=preparation.get("section4");
        if(!(sectionValue instanceof Map<?,?> section))return zero();
        Object netValue=section.get("netItc");
        if(!(netValue instanceof Map<?,?> net))return zero();
        return new TaxAmounts(n(decimal(net.get("taxableValue"))),n(decimal(net.get("cgst"))),
                n(decimal(net.get("sgst"))),n(decimal(net.get("igst"))),n(decimal(net.get("cess"))));
    }

    private BigDecimal decimal(Object value){
        return value instanceof BigDecimal amount?amount:BigDecimal.ZERO;
    }

    private AnnualRow row(String code,String particulars,List<AnnualCell> cells,String status,String note){
        return new AnnualRow(code,particulars,cells,status,note);
    }

    private AnnualRow taxRow(String code,String particulars,TaxAmounts amounts,String status,String note){
        return row(code,particulars,List.of(AnnualCell.amount(amounts.taxable()),AnnualCell.amount(amounts.cgst()),
                AnnualCell.amount(amounts.sgst()),AnnualCell.amount(amounts.igst()),AnnualCell.amount(amounts.cess())),status,note);
    }

    private AnnualRow unavailableRow(String code,String particulars,int cells,String note){
        return row(code,particulars,Collections.nCopies(cells,AnnualCell.unavailable()),"NOT_RECORDED",note);
    }

    private AnnualTable table(String part,String number,String title,List<String> columns,List<AnnualRow> rows,String sourceNote){
        return new AnnualTable(part,number,title,columns,rows,sourceNote);
    }

    private List<AnnualTable> buildAnnualTables(List<GSTReportDataService.Entry> entries,
            TaxAmounts b2c,TaxAmounts b2b,TaxAmounts zeroRated,TaxAmounts rcm,TaxAmounts creditTaxable,
            TaxAmounts debitTaxable,TaxAmounts zeroRatedNoTax,TaxAmounts outwardReverseCharge,TaxAmounts exempt,
            TaxAmounts nilRated,TaxAmounts nonGst,TaxAmounts creditNonTax,TaxAmounts debitNonTax,
            List<GSTReturn> declared,TaxAmounts declaredInput,TaxAmounts eligibleInput,TaxAmounts statementInput,
            TaxAmounts nextYearStatementInput,BigDecimal declaredReversal,BigDecimal declaredPayable,
            BigDecimal declaredPaid,List<GSTPayment> payments,int monthsWithReturns,int monthsWithStatements,
            int monthsWithNextYearStatements,TaxAmounts combinedExemptAndNonGst){
        List<AnnualTable> tables=new ArrayList<>();
        List<String> taxColumns=List.of("Taxable Value","Central Tax","State/UT Tax","Integrated Tax","Cess");
        List<AnnualRow> section4=new ArrayList<>();
        section4.add(taxRow("A","Supplies made to unregistered persons (B2C)",b2c,"BOOKS","Confirmed sales records in the financial year."));
        section4.add(taxRow("B","Supplies made to registered persons (B2B)",b2b,"BOOKS","Confirmed sales records in the financial year."));
        section4.add(taxRow("C","Zero-rated supplies (export/SEZ/payment split not recorded)",zeroRated,"PARTIAL","Zero-rated book supplies are shown, but export, SEZ and tax-payment classification is not available."));
        section4.add(unavailableRow("D","Supplies to SEZs on payment of tax",5,"SEZ status is not recorded separately."));
        section4.add(unavailableRow("E","Deemed exports",5,"Deemed-export status is not recorded."));
        section4.add(unavailableRow("F","Advances on which tax is paid but invoice not issued",5,"Advance records are not included in the GST report source."));
        section4.add(taxRow("G","Inward supplies liable to reverse charge",rcm,"PARTIAL","Purchase entries marked reverse charge; self-assessed liability/payment is not separately verified."));
        section4.add(unavailableRow("G1","Section 9(5) e-commerce supplies",5,"Section 9(5) supplies are not separately classified."));
        section4.add(taxRow("H","Sub-total (A to G1) - known book values only",add(add(add(b2c,b2b),zeroRated),rcm),"PARTIAL","Not a complete statutory subtotal because D, E, F and G1 source values are unavailable."));
        section4.add(taxRow("I","Credit notes for supplies in B to E",creditTaxable,"BOOKS","Confirmed sales credit notes by note date; negative amounts reduce supplies."));
        section4.add(taxRow("J","Debit notes for supplies in B to E",debitTaxable,"BOOKS","Confirmed sales debit notes by note date."));
        section4.add(unavailableRow("K","Supplies/tax declared through amendments (+)",5,"Amendment records are not available as a separate source."));
        section4.add(unavailableRow("L","Supplies/tax reduced through amendments (-)",5,"Amendment records are not available as a separate source."));
        section4.add(unavailableRow("M","Sub-total (I to L)",5,"Cannot be calculated completely because amendment values are not recorded."));
        section4.add(unavailableRow("N","Supplies and advances on which tax is to be paid",5,"Cannot be calculated completely from available return-declaration records."));
        tables.add(table("Pt. II","4","Details of supplies on which tax is payable",taxColumns,section4,
                "Books-based values; compare with filed GSTR-1 and GSTR-3B records. A subtotal marked PARTIAL is not a filing figure."));

        List<AnnualRow> section5=new ArrayList<>();
        section5.add(taxRow("A","Zero-rated supplies without payment of tax (classification incomplete)",zeroRatedNoTax,"PARTIAL","Zero-rated supplies with zero recorded tax; export/SEZ and LUT status is not stored."));
        section5.add(unavailableRow("B","Supplies to SEZs without payment of tax",5,"SEZ and LUT classifications are not recorded."));
        section5.add(taxRow("C","Outward supplies liable to recipient reverse charge",outwardReverseCharge,"PARTIAL","Based on sales entries marked reverse charge."));
        section5.add(unavailableRow("C1","Section 9(5) e-commerce supplies",5,"Section 9(5) supplies are not separately classified."));
        section5.add(taxRow("D","Exempted supplies",exempt,"BOOKS","Classified from confirmed invoice line supply type."));
        section5.add(taxRow("E","Nil-rated supplies",nilRated,"BOOKS","Classified from confirmed invoice line supply type."));
        section5.add(taxRow("F","Non-GST supplies",nonGst,"BOOKS","Kept separate for statutory classification."));
        section5.add(taxRow("Custom","Exempted + Non-GST (combined dashboard view)",combinedExemptAndNonGst,"CUSTOM_VIEW","Combined at your request for convenience; do not use this custom row in place of statutory Table 5 D and F."));
        section5.add(taxRow("G","Sub-total (A to F) - known book values only",add(add(add(zeroRatedNoTax,outwardReverseCharge),exempt),add(nilRated,nonGst)),"PARTIAL","Not a complete statutory subtotal because B and C1 are unavailable."));
        section5.add(taxRow("H","Credit notes for supplies in A to F",creditNonTax,"BOOKS","Confirmed notes with non-taxable supply classification."));
        section5.add(taxRow("I","Debit notes for supplies in A to F",debitNonTax,"BOOKS","Confirmed notes with non-taxable supply classification."));
        section5.add(unavailableRow("J","Supplies declared through amendments (+)",5,"Amendment records are not available separately."));
        section5.add(unavailableRow("K","Supplies reduced through amendments (-)",5,"Amendment records are not available separately."));
        section5.add(unavailableRow("L","Sub-total (H to K)",5,"Cannot be calculated completely because amendment values are not recorded."));
        section5.add(unavailableRow("M","Turnover on which tax is not to be paid",5,"Cannot be calculated completely from available book and filed-return records."));
        section5.add(unavailableRow("N","Total turnover (including advances)",5,"Depends on unavailable Table 4N and Table 5M filing values."));
        tables.add(table("Pt. II","5","Details of outward supplies on which tax is not payable",taxColumns,section5,
                "The requested exempt-plus-non-GST combined amount is an additional dashboard view. Statutory rows D and F remain separate."));

        List<AnnualRow> section6=new ArrayList<>();
        List<String> itcColumns=List.of("Type / classification","Central Tax","State/UT Tax","Integrated Tax","Cess");
        List<AnnualCell> declaredInputCells=new ArrayList<>();
        declaredInputCells.add(AnnualCell.text("GSTR-3B Table 4A"));
        declaredInputCells.addAll(headCells(declaredInput,monthsWithReturns>0));
        section6.add(row("A","Total ITC availed through filed GSTR-3B (saved return totals)",declaredInputCells,
                coverageStatus(monthsWithReturns,12),monthsWithReturns+" of 12 financial-year months have saved declared-return totals."));
        section6.add(unavailableRow("A1","Preceding-FY ITC availed in this FY (excluding reclaim)",5,"Prior-year ITC is not separately tracked."));
        section6.add(unavailableRow("A2","Net ITC of the financial year (A - A1)",5,"A1 is unavailable, so A2 is not calculated."));
        section6.add(unavailableRow("B","Inward supplies (excluding imports and RCM)",5,"Input, capital-goods and input-service classifications are not recorded."));
        section6.add(unavailableRow("","Inputs",5,"Invoice lines do not identify the statutory ITC category."));
        section6.add(unavailableRow("","Capital Goods",5,"Invoice lines do not identify the statutory ITC category."));
        section6.add(unavailableRow("","Input Services",5,"Invoice lines do not identify the statutory ITC category."));
        section6.add(row("B*","Eligible inward ITC approved in workspace (not classified)",
                eligibleCells(eligibleInput),"PARTIAL","Internal eligible-ITC decisions with exact GSTR-2B matches; classification into input/capital goods/input services is not stored."));
        section6.add(unavailableRow("C","Unregistered RCM inward supplies",5,"RCM payment and ITC classification are not separately verified."));
        section6.add(unavailableRow("","Inputs",5,"RCM input category is not recorded."));
        section6.add(unavailableRow("","Capital Goods",5,"RCM input category is not recorded."));
        section6.add(unavailableRow("","Input Services",5,"RCM input category is not recorded."));
        section6.add(unavailableRow("D","Registered RCM inward supplies",5,"RCM payment and ITC classification are not separately verified."));
        section6.add(unavailableRow("","Inputs",5,"RCM input category is not recorded."));
        section6.add(unavailableRow("","Capital Goods",5,"RCM input category is not recorded."));
        section6.add(unavailableRow("","Input Services",5,"RCM input category is not recorded."));
        section6.add(unavailableRow("E","Import of goods",5,"Customs import/ICEGATE records are not integrated."));
        section6.add(unavailableRow("","Inputs",5,"Import ITC category is not recorded."));
        section6.add(unavailableRow("","Capital Goods",5,"Import ITC category is not recorded."));
        section6.add(unavailableRow("F","Import of services",5,"Import-of-service classification is not recorded."));
        section6.add(unavailableRow("G","Input tax credit received from ISD",5,"ISD documents are not separately recorded."));
        section6.add(unavailableRow("H","ITC reclaimed under the provisions of the Act",5,"Reclaim records are not separately classified."));
        section6.add(unavailableRow("I","Sub-total (B to H)",5,"Cannot be calculated completely because categories B-H are not fully classified."));
        section6.add(unavailableRow("J","Difference (I - A2)",5,"Depends on unavailable A2 and I values."));
        section6.add(unavailableRow("K","Transition credit through TRAN-I",5,"Transition credit is not recorded."));
        section6.add(unavailableRow("L","Transition credit through TRAN-II",5,"Transition credit is not recorded."));
        section6.add(unavailableRow("M","ITC through ITC-01, ITC-02 and ITC-02A",5,"These forms are not recorded."));
        section6.add(unavailableRow("N","Sub-total (K to M)",5,"Transition and other-form ITC is not recorded."));
        section6.add(unavailableRow("O","Total ITC availed (I + N)",5,"Cannot be calculated completely from available ITC classifications."));
        tables.add(table("Pt. III","6","Details of ITC availed",itcColumns,section6,
                "Filed GSTR-3B totals are only populated when saved in the application. Internally eligible ITC is not assumed to have been availed."));

        List<AnnualRow> section7=new ArrayList<>();
        List<String> reversalColumns=List.of("Central Tax","State/UT Tax","Integrated Tax","Cess","Aggregate reversal recorded");
        for(String[] detail:List.of(new String[]{"A","As per Rule 37"},new String[]{"A1","As per Rule 37A"},
                new String[]{"A2","As per Rule 38"},new String[]{"B","As per Rule 39"},new String[]{"C","As per Rule 42"},
                new String[]{"D","As per Rule 43"},new String[]{"E","As per section 17(5)"},
                new String[]{"F","Reversal of TRAN-I credit"},new String[]{"G","Reversal of TRAN-II credit"},
                new String[]{"H","Other reversals (specification not recorded)"})){
            section7.add(unavailableRow(detail[0],detail[1],5,"Rule-wise and tax-head reversal details are not stored."));
        }
        section7.add(row("I","Total ITC reversal (aggregate saved GSTR-3B value)",
                List.of(AnnualCell.unavailable(),AnnualCell.unavailable(),AnnualCell.unavailable(),AnnualCell.unavailable(),
                        monthsWithReturns>0?AnnualCell.amount(declaredReversal):AnnualCell.unavailable()),
                coverageStatus(monthsWithReturns,12),"Saved returns contain one aggregate reversal amount, without tax-head or rule-wise split."));
        section7.add(unavailableRow("J","Net ITC available for utilization (6O - 7I)",5,"6O and tax-head reversal detail are incomplete."));
        tables.add(table("Pt. III","7","Details of ITC reversed and ineligible ITC",reversalColumns,section7,
                "Only aggregate reversal amounts saved from declared returns are available; rule-specific rows are not inferred."));

        List<AnnualRow> section8=new ArrayList<>();
        List<String> otherItcColumns=List.of("Central Tax","State/UT Tax","Integrated Tax","Cess");
        section8.add(row("A","ITC as per imported GSTR-2B statement lines",headCells(statementInput,monthsWithStatements>0),
                coverageStatus(monthsWithStatements,12),monthsWithStatements+" of 12 financial-year months contain imported statement lines."));
        section8.add(row("B","Eligible inward ITC approved in the workspace",headCells(eligibleInput,true),
                "PARTIAL","Internal exact-match and review value; compare with Table 6(B) and filed GSTR-3B."));
        section8.add(row("C","FY inward invoices appearing in next FY GSTR-2B (Apr-Sep)",headCells(nextYearStatementInput,monthsWithNextYearStatements>0),
                coverageStatus(monthsWithNextYearStatements,6),monthsWithNextYearStatements+" of 6 next-financial-year statement months contain imports."));
        section8.add(unavailableRow("D","Difference [A - (B + C)]",4,"Table 6(B) classification and subsequent-availment evidence are incomplete."));
        section8.add(unavailableRow("E","ITC available but not availed (out of D)",4,"Not recorded separately."));
        section8.add(unavailableRow("F","ITC available but ineligible (out of D)",4,"Not recorded separately by statutory category."));
        section8.add(unavailableRow("G","IGST paid on import of goods",4,"Customs/ICEGATE data is not integrated."));
        section8.add(unavailableRow("H","IGST credit availed on import in this FY",4,"Import credit is not separately recorded."));
        section8.add(unavailableRow("H1","IGST credit availed on import in next FY",4,"Next-year import credit is not separately recorded."));
        section8.add(unavailableRow("I","Difference (G - H - H1)",4,"Import tax and credit data is unavailable."));
        section8.add(unavailableRow("J","ITC available but not availed on imports",4,"Import credit data is unavailable."));
        section8.add(unavailableRow("K","Total ITC to be lapsed in current FY",4,"Depends on unavailable Table 8E, 8F and 8J."));
        tables.add(table("Pt. III","8","Other ITC related information",otherItcColumns,section8,
                "GSTR-2B values reflect imported statement rows only, not portal totals unless all relevant periods were imported."));

        List<AnnualRow> section9=new ArrayList<>();
        Map<String,BigDecimal> paidByHead=new HashMap<>();
        for(GSTPayment payment:payments){
            paidByHead.merge("IGST",n(payment.getIgst()),BigDecimal::add);
            paidByHead.merge("CGST",n(payment.getCgst()),BigDecimal::add);
            paidByHead.merge("SGST",n(payment.getSgst()),BigDecimal::add);
            paidByHead.merge("CESS",n(payment.getCess()),BigDecimal::add);
        }
        List<String> paymentColumns=List.of("Tax payable (head split)","Paid through cash (not stored)",
                "Paid through ITC (not stored)","Recorded payment evidence by head",
                "Tax paid per saved GSTR-3B (aggregate)");
        for(String[] head:List.of(new String[]{"IGST","Integrated Tax"},new String[]{"CGST","Central Tax"},
                new String[]{"SGST","State/UT Tax"},new String[]{"CESS","Cess"})){
            section9.add(row(head[0],head[1],List.of(AnnualCell.unavailable(),AnnualCell.unavailable(),
                    AnnualCell.unavailable(),payments.isEmpty()?AnnualCell.unavailable():AnnualCell.amount(paidByHead.getOrDefault(head[0],BigDecimal.ZERO)),
                    AnnualCell.unavailable()),payments.isEmpty()?"NOT_RECORDED":"PARTIAL",
                    "Payment evidence is not divided into cash and ITC; tax payable is not stored by head."));
        }
        for(String head:List.of("Interest","Late fee","Penalty","Other")){
            section9.add(unavailableRow(head,head,5,"Interest, late fee, penalty and other liabilities are not recorded by head."));
        }
        section9.add(row("Total","Saved return totals / recorded payment evidence",
                List.of(declared.isEmpty()?AnnualCell.unavailable():AnnualCell.amount(declaredPayable),
                        AnnualCell.unavailable(),AnnualCell.unavailable(),
                        payments.isEmpty()?AnnualCell.unavailable():AnnualCell.amount(sumPayments(payments)),
                        declared.isEmpty()?AnnualCell.unavailable():AnnualCell.amount(declaredPaid)),
                declared.isEmpty()&&payments.isEmpty()?"NOT_RECORDED":"PARTIAL",
                "Declared tax payable/paid are aggregate saved-return values; payment references are separate evidence and may not equal portal ledger utilization."));
        tables.add(table("Pt. IV","9","Details of tax paid",paymentColumns,section9,
                "This application stores aggregate tax paid and payment evidence, but not the statutory cash-versus-ITC head-wise utilization."));

        List<String> priorYearColumns=List.of("Taxable Value","Central Tax","State/UT Tax","Integrated Tax","Cess");
        List<AnnualRow> section10to13=List.of(
                unavailableRow("10","Previous-FY supplies/tax declared through amendments (+)",5,"Prior-year amendment declarations are not stored by original financial year."),
                unavailableRow("11","Previous-FY supplies/tax reduced through amendments (-)",5,"Prior-year amendment declarations are not stored by original financial year."),
                unavailableRow("12","ITC of this FY reversed in next FY",5,"Next-year ITC reversal is not linked to the prior financial year."),
                unavailableRow("13","ITC of this FY availed in next FY",5,"Next-year ITC availed is not linked to the prior financial year."),
                unavailableRow("Total turnover","5N + 10 - 11",5,"Depends on unavailable Table 5N, Table 10 and Table 11 values."));
        tables.add(table("Pt. V","10-13","Previous-FY transactions declared in the following FY",priorYearColumns,section10to13,
                "Cross-financial-year amendments and ITC claims are not inferred from note date alone."));
        List<AnnualRow> section14=new ArrayList<>();
        for(String[] head:List.of(new String[]{"IGST","Integrated Tax"},new String[]{"CGST","Central Tax"},
                new String[]{"SGST","State/UT Tax"},new String[]{"CESS","Cess"},new String[]{"INTEREST","Interest"})){
            section14.add(unavailableRow(head[0],head[1],2,"Differential tax and payment on previous-FY declarations are not stored."));
        }
        tables.add(table("Pt. V","14","Differential tax paid",List.of("Payable","Paid"),section14,
                "No head-wise differential declaration/payment records are available."));

        List<AnnualRow> section15=new ArrayList<>();
        for(String[] detail:List.of(new String[]{"A","Total refund claimed"},new String[]{"B","Total refund sanctioned"},
                new String[]{"C","Total refund rejected"},new String[]{"D","Total refund pending"},
                new String[]{"E","Total demand of taxes"},new String[]{"F","Taxes paid against demands"},
                new String[]{"G","Total demands pending"})){
            section15.add(unavailableRow(detail[0],detail[1],7,"Refund and demand records are not maintained in this report source."));
        }
        tables.add(table("Pt. VI","15","Particulars of demands and refunds",
                List.of("Central Tax","State/UT Tax","Integrated Tax","Cess","Interest","Penalty","Late fee / Others"),
                section15,"Refund and demand data is not integrated; values are marked Not recorded."));
        List<AnnualRow> section16=List.of(
                unavailableRow("A","Supplies received from composition taxpayers",5,"Supplier composition status is not recorded."),
                unavailableRow("B","Deemed supply under section 143",5,"Section 143 transactions are not separately recorded."),
                unavailableRow("C","Goods sent on approval basis but not returned",5,"Approval-basis records are not available."));
        tables.add(table("Pt. VI","16","Other inward supply information",taxColumns,section16,
                "Composition supplier, deemed supply and approval-basis transaction classifications are not stored."));
        tables.add(table("Pt. VI","17","HSN-wise summary of outward supplies",
                List.of("UQC","Total Quantity","Taxable Value","Rate of Tax","Central Tax","State/UT Tax","Integrated Tax","Cess"),
                hsnRows(entries,"SALES"),"Grouped by HSN/SAC, GST UQC and rate from confirmed sales invoice lines and confirmed notes by document date."));
        tables.add(table("Pt. VI","18","HSN-wise summary of inward supplies",
                List.of("UQC","Total Quantity","Taxable Value","Rate of Tax","Central Tax","State/UT Tax","Integrated Tax","Cess"),
                hsnRows(entries,"PURCHASE"),"Grouped by HSN/SAC, GST UQC and rate from confirmed purchase invoice lines and confirmed notes by document date."));
        tables.add(table("Pt. VI","19","Late fee payable and paid",List.of("Payable","Paid"),
                List.of(unavailableRow("A","Central Tax",2,"Late fee liabilities and payments are not recorded."),
                        unavailableRow("B","State Tax",2,"Late fee liabilities and payments are not recorded.")),
                "Late-fee amounts are marked Not recorded, not zero."));
        return tables;
    }

    private List<AnnualCell> headCells(TaxAmounts amounts,boolean available){
        if(!available)return Collections.nCopies(4,AnnualCell.unavailable());
        return List.of(AnnualCell.amount(amounts.cgst()),AnnualCell.amount(amounts.sgst()),
                AnnualCell.amount(amounts.igst()),AnnualCell.amount(amounts.cess()));
    }

    private String coverageStatus(int availablePeriods,int requiredPeriods){
        if(availablePeriods==0)return "NOT_RECORDED";
        return availablePeriods==requiredPeriods?"RECORDED":"PARTIAL";
    }

    private List<AnnualCell> eligibleCells(TaxAmounts amounts){
        return List.of(AnnualCell.text("Not split by classification"),AnnualCell.amount(amounts.cgst()),
                AnnualCell.amount(amounts.sgst()),AnnualCell.amount(amounts.igst()),AnnualCell.amount(amounts.cess()));
    }

    private BigDecimal sumPayments(List<GSTPayment> payments){
        BigDecimal total=BigDecimal.ZERO;
        for(GSTPayment payment:payments)total=total.add(n(payment.getIgst())).add(n(payment.getCgst()))
                .add(n(payment.getSgst())).add(n(payment.getCess()));
        return total;
    }

    private List<AnnualRow> hsnRows(List<GSTReportDataService.Entry> entries,String direction){
        record Key(String code,String uqc,BigDecimal rate){}
        Map<Key,TaxAmounts> amounts=new TreeMap<>(Comparator.comparing(Key::code)
                .thenComparing(Key::uqc).thenComparing(Key::rate));
        Map<Key,BigDecimal> quantity=new HashMap<>();
        Map<Key,String> descriptions=new HashMap<>();
        for(var entry:entries){
            if(!direction.equals(entry.direction()))continue;
            String code=entry.code()==null||entry.code().isBlank()?"UNCLASSIFIED":entry.code().trim();
            String uqc=entry.uqc()==null||entry.uqc().isBlank()?"":entry.uqc().trim();
            Key key=new Key(code,uqc,entry.rate().stripTrailingZeros());
            amounts.merge(key,entry.amounts(),GSTReportDataService::add);
            quantity.merge(key,entry.quantity(),BigDecimal::add);
            descriptions.putIfAbsent(key,entry.description()==null?"":entry.description());
        }
        List<AnnualRow> rows=new ArrayList<>();
        amounts.forEach((key,value)->{
            boolean completeHsn=key.code().matches("\\d{4,8}");
            boolean hasUqc=!key.uqc().isBlank();
            String note=hasUqc && completeHsn
                    ? "Confirm HSN/SAC, UQC and rate against source documents."
                    : "GST UQC or a valid 4-8 digit HSN/SAC is missing; update the product and review before filing.";
            rows.add(row(key.code(),descriptions.get(key),
                List.of(hasUqc?AnnualCell.text(key.uqc()):AnnualCell.unavailable(),
                        AnnualCell.amount(quantity.get(key)),AnnualCell.amount(value.taxable()),
                        AnnualCell.amount(key.rate()),AnnualCell.amount(value.cgst()),AnnualCell.amount(value.sgst()),
                        AnnualCell.amount(value.igst()),AnnualCell.amount(value.cess())),
                completeHsn&&hasUqc?"RECORDED":"PARTIAL",note));
        });
        return rows;
    }
}
