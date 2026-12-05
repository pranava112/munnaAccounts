package com.vpm.Accounts.Service.GST;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vpm.Accounts.DTO.GST.ReportDtos.TaxAmounts;
import com.vpm.Accounts.Entity.GST.*;
import com.vpm.Accounts.Repository.GST.*;
import com.vpm.Accounts.Enum.InvoiceStatus;
import com.vpm.Accounts.security.TenantContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.core.context.SecurityContextHolder;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import static com.vpm.Accounts.Service.GST.GSTReportDataService.*;

@Service
@Transactional(readOnly=true)
public class GSTComplianceService {
    private final GSTReportDataService data;
    private final TaxInvoiceRepository invoices;
    private final GSTItcDecisionRepository decisions;
    private final GSTStatementLineRepository statements;
    private final GSTPaymentRepository payments;
    private final GSTFilingRecordRepository filings;
    private final TaxPeriodRepository periods;
    private final GSTReturnRepository returns;
    private final GSTUtilizationService utilization;
    private final ObjectMapper json;
    public GSTComplianceService(GSTReportDataService data,TaxInvoiceRepository invoices,GSTItcDecisionRepository decisions,
            GSTStatementLineRepository statements,GSTPaymentRepository payments,GSTFilingRecordRepository filings,
            TaxPeriodRepository periods,GSTReturnRepository returns,GSTUtilizationService utilization,ObjectMapper json) {
        this.data=data;this.invoices=invoices;this.decisions=decisions;this.statements=statements;this.payments=payments;
        this.filings=filings;this.periods=periods;this.returns=returns;this.utilization=utilization;this.json=json;
    }
    @org.springframework.beans.factory.annotation.Autowired
    private GSTRegistrationRepository registrations;
    private Long registrationsFor(String gstin) {
        return registrations.findAll().stream().filter(r->Objects.equals(gstin,r.getGstin())).map(GSTRegistration::getId)
                .findFirst().orElseThrow(()->new IllegalArgumentException("Purchase company GST registration not found"));
    }
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.beans.factory.ObjectProvider<EInvoiceProvider> eInvoiceProvider;
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.beans.factory.ObjectProvider<EWayBillProvider> eWayBillProvider;
    @Value("${gst.gateway.live-enabled:false}")
    private boolean liveGatewayEnabled;
    public Map<String,Object> gateway() {
        data.enabled();
        boolean eInvoiceAdapterAvailable=eInvoiceProvider.getIfAvailable()!=null;
        boolean eWayBillAdapterAvailable=eWayBillProvider.getIfAvailable()!=null;
        return Map.of(
                "configured",eInvoiceAdapterAvailable && eWayBillAdapterAvailable && liveGatewayEnabled,
                "eInvoiceAdapterAvailable",eInvoiceAdapterAvailable,
                "eWayBillAdapterAvailable",eWayBillAdapterAvailable,
                "liveActionsEnabled",liveGatewayEnabled,
                "returnFilingAvailable",false,
                "mode","PREPARATION_ONLY",
                "message","GST return summaries and exports are workpapers only. Live GST portal filing is not connected."
        );
    }
    @org.springframework.beans.factory.annotation.Autowired
    private com.vpm.Accounts.Service.AuditService audit;
    private String state(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException("Cannot preserve GST audit state",e);}}
    private String actor(){var a=SecurityContextHolder.getContext().getAuthentication();return a==null?"system":a.getName();}
    private YearMonth month(String value){try{return YearMonth.parse(value);}catch(Exception e){throw new IllegalArgumentException("Period must be YYYY-MM");}}
    public void open(LocalDate date){
        if(date==null)throw new IllegalArgumentException("Date is required");
        for(var p:periods.findAll()) if(p.isLocked() && p.getStartDate()!=null && p.getEndDate()!=null
                && !date.isBefore(p.getStartDate()) && !date.isAfter(p.getEndDate())) throw new IllegalStateException("GST period is locked");
    }
    public static String fingerprint(TaxInvoice i){
        String text=i.getInvoiceNumber()+"|"+i.getInvoiceDate()+"|"+i.getSupplierGSTIN()+"|"+i.getCustomerGSTIN()+"|"
                +i.getSupplierDocumentNumber()+"|"+i.getStatus()+"|"+i.isReverseCharge()+"|"+i.getSupplyType();
        for(var l:i.getLines())text+="|"+l.getId()+"|"+l.getHsnSacCode()+"|"+l.getQuantity()+"|"+l.getTaxableAmount()+"|"+l.getCgst()+"|"+l.getSgst()+"|"+l.getIgst()+"|"+l.getCess();
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    public record Match(Long invoiceId,String invoiceNumber,String supplierDocumentNumber,String supplierGstin,
            LocalDate invoiceDate,TaxAmounts books,String matchStatus,String decision,String reason){}
    public List<Match> matching(String period,Long registrationId){
        var m=month(period);var r=data.registration(registrationId);
        var source=data.invoices(m.atDay(1),m.atEndOfMonth(),r.getId()).stream().filter(i->"PURCHASE".equals(i.getTransactionType())).toList();
        List<GSTStatementLine> imported=statementLines(period,r.getId());
        var reviewed=decisions.findAllByTenantId(TenantContext.require());
        var bookEntries=data.entries(m.atDay(1),m.atEndOfMonth(),r.getId());
        List<Match> result=new ArrayList<>();
        for(var i:source){
            String number=i.getSupplierDocumentNumber()==null?i.getInvoiceNumber():i.getSupplierDocumentNumber();
            var candidates=imported.stream().filter(s->"INVOICE".equals(s.getDocumentType()) && eq(s.getSupplierGstin(),i.getSupplierGSTIN())
                    && eq(s.getInvoiceNumber(),number) && s.getInvoiceDate().equals(i.getInvoiceDate())).toList();
            TaxAmounts book=amounts(i);
            String match=candidates.isEmpty()?"MISSING_IN_2B":candidates.size()>1?"DUPLICATE":
                !Boolean.TRUE.equals(candidates.get(0).getEligible())?"INELIGIBLE_IN_2B":equalTax(book,amounts(candidates.get(0)))?"MATCHED":"AMOUNT_MISMATCH";
            boolean pendingAdjustments=imported.stream().anyMatch(s->!"INVOICE".equals(s.getDocumentType()) && eq(s.getSupplierGstin(),i.getSupplierGSTIN())
                    && bookEntries.stream().noneMatch(e->e.adjustment() && "PURCHASE".equals(e.direction()) && eq(e.number(),s.getInvoiceNumber()) && e.date().equals(s.getInvoiceDate()) && eq(e.partyGstin(),s.getSupplierGstin())));
            if(pendingAdjustments)match="STATEMENT_ADJUSTMENTS_PENDING";
            var d=reviewed.stream().filter(v->i.getId().equals(v.getInvoiceId())).findFirst().orElse(null);
            String decision=d==null?"PENDING":!Objects.equals(d.getInvoiceFingerprint(),fingerprint(i))?"STALE":d.getStatus();
            // Approval is invalidated if the imported statement is subsequently changed.
            if("ELIGIBLE".equals(decision) && !"MATCHED".equals(match))decision="STALE";
            result.add(new Match(i.getId(),i.getInvoiceNumber(),number,i.getSupplierGSTIN(),i.getInvoiceDate(),book,match,decision,d==null?null:d.getReason()));
        }
        return result;
    }
    private boolean eq(String a,String b){return a!=null && b!=null && a.trim().equalsIgnoreCase(b.trim());}
    private boolean equalTax(TaxAmounts a,TaxAmounts b){return a.taxable().compareTo(b.taxable())==0 && a.cgst().compareTo(b.cgst())==0
            && a.sgst().compareTo(b.sgst())==0 && a.igst().compareTo(b.igst())==0 && a.cess().compareTo(b.cess())==0;}
    public static TaxAmounts amounts(TaxInvoice i){return new TaxAmounts(n(i.getTaxableAmount()),n(i.getCgst()),n(i.getSgst()),n(i.getIgst()),n(i.getCess()));}
    private TaxAmounts amounts(GSTStatementLine i){return new TaxAmounts(n(i.getTaxableAmount()),n(i.getCgst()),n(i.getSgst()),n(i.getIgst()),n(i.getCess()));}
    public List<GSTStatementLine> statementLines(String period,Long registrationId){
        month(period);String gstin=data.registration(registrationId).getGstin();
        return statements.findAllByTenantId(TenantContext.require()).stream().filter(s->gstin.equals(s.getGstin()) && period.equals(s.getPeriod())).toList();
    }
    @Transactional
    public List<GSTStatementLine> importStatement(String period,Long registrationId,List<GSTStatementLine> rows){
        var m=month(period);open(m.atDay(1));String gstin=data.registration(registrationId).getGstin();
        if(rows==null || rows.isEmpty() || rows.size()>20000)throw new IllegalArgumentException("Import 1 to 20000 statement rows");
        var existing=statementLines(period,registrationId);Set<String> keys=new HashSet<>();
        List<GSTStatementLine> saved=new ArrayList<>();
        for(var input:rows){
            if(input.getSupplierGstin()==null || !input.getSupplierGstin().toUpperCase().matches("[0-9]{2}[A-Z0-9]{13}")
                    || input.getInvoiceNumber()==null || input.getInvoiceNumber().isBlank() || input.getInvoiceDate()==null)
                throw new IllegalArgumentException("Every row requires supplier GSTIN, document number and date");
            String type=input.getDocumentType()==null?"INVOICE":input.getDocumentType().toUpperCase();
            if(!Set.of("INVOICE","CREDIT_NOTE","DEBIT_NOTE").contains(type))throw new IllegalArgumentException("Unsupported statement document type");
            String key=input.getSupplierGstin().trim().toUpperCase()+"|"+input.getInvoiceNumber().trim().toUpperCase()+"|"+input.getInvoiceDate()+"|"+type;
            if(!keys.add(key))throw new IllegalArgumentException("Duplicate document in import: "+input.getInvoiceNumber());
            var row=existing.stream().filter(s->eq(s.getSupplierGstin(),input.getSupplierGstin()) && eq(s.getInvoiceNumber(),input.getInvoiceNumber())
                    && s.getInvoiceDate().equals(input.getInvoiceDate()) && type.equals(s.getDocumentType())).findFirst().orElseGet(GSTStatementLine::new);
            row.setGstin(gstin);row.setPeriod(period);row.setSupplierGstin(input.getSupplierGstin().trim().toUpperCase());
            row.setInvoiceNumber(input.getInvoiceNumber().trim());row.setInvoiceDate(input.getInvoiceDate());row.setDocumentType(type);
            for(BigDecimal value:List.of(n(input.getTaxableAmount()),n(input.getCgst()),n(input.getSgst()),n(input.getIgst()),n(input.getCess())))
                if(value.signum()<0 || value.scale()>2)throw new IllegalArgumentException("Statement amounts must be non-negative with at most 2 decimals");
            row.setTaxableAmount(n(input.getTaxableAmount()));row.setCgst(n(input.getCgst()));row.setSgst(n(input.getSgst()));
            row.setIgst(n(input.getIgst()));row.setCess(n(input.getCess()));row.setEligible(Boolean.TRUE.equals(input.getEligible()));
            saved.add(statements.save(row));
        }
        audit.record("GST_2B_IMPORT","GSTStatementLine",null,null,state(Map.of("period",period,"gstin",gstin,"documents",saved.size())));
        return saved;
    }
    public record Review(String status,String reason){}
    @Transactional
    public GSTItcDecision review(Long invoiceId,Review review){
        data.enabled();
        TaxInvoice i=invoices.findAllByOrderByInvoiceDateDesc().stream().filter(v->invoiceId.equals(v.getId())).findFirst()
                .orElseThrow(()->new IllegalArgumentException("Purchase invoice not found"));
        open(i.getInvoiceDate());
        if(!"PURCHASE".equals(i.getTransactionType()) || !Set.of(InvoiceStatus.CONFIRMED,InvoiceStatus.E_INVOICE_GENERATED,InvoiceStatus.E_WAY_BILL_GENERATED).contains(i.getStatus()))
            throw new IllegalArgumentException("Review an active purchase invoice");
        if(review==null || !Set.of("PENDING","ELIGIBLE","INELIGIBLE","REVERSED").contains(review.status())
                || review.reason()==null || review.reason().isBlank())throw new IllegalArgumentException("Choose a decision and enter its reason");
        if("ELIGIBLE".equals(review.status())){
            var m=YearMonth.from(i.getInvoiceDate());
            var r=data.registration(registrationsFor(i.getCustomerGSTIN()));
            if(matching(m.toString(),r.getId()).stream().noneMatch(v->invoiceId.equals(v.invoiceId()) && "MATCHED".equals(v.matchStatus())))
                throw new IllegalArgumentException("Eligible ITC requires an exact eligible GSTR-2B match");
            if(i.isReverseCharge())throw new IllegalArgumentException("RCM ITC requires payment verification; do not claim it through a domestic 2B approval");
        }
        var d=decisions.findAllByTenantId(TenantContext.require()).stream().filter(v->invoiceId.equals(v.getInvoiceId())).findFirst().orElseGet(GSTItcDecision::new);
        String before=state(d);
        d.setInvoiceId(invoiceId);d.setStatus(review.status());d.setReason(review.reason().trim());d.setReviewedBy(actor());
        d.setReviewedAt(LocalDateTime.now());d.setInvoiceFingerprint(fingerprint(i));decisions.save(d);audit.record("GST_ITC_REVIEW","GSTItcDecision",d.getId(),before,state(d));return d;
    }
    public Map<String,Object> preparation(String period,Long registrationId){
        var m=month(period);var r=data.registration(registrationId);var entries=data.entries(m.atDay(1),m.atEndOfMonth(),r.getId());
        Map<String,TaxAmounts> section=new LinkedHashMap<>();for(String k:List.of("outwardTaxable","zeroRated","nilExempt","inwardReverseCharge","nonGstOutward"))section.put(k,zero());
        TaxAmounts available=zero(),reversed=zero(),ineligible=zero(),pending=zero();
        var matches=matching(period,r.getId());Map<Long,String> review=new HashMap<>();matches.forEach(v->review.put(v.invoiceId(),v.decision()));
        // Include prior-period invoice decisions for notes issued this month.
        var allDecisions=decisions.findAllByTenantId(TenantContext.require());
        for(var e:entries){
            if("SALES".equals(e.direction())){
                String key=switch(e.supplyType()){case "ZERO_RATED"->"zeroRated";case "NIL_RATED","EXEMPT"->"nilExempt";case "NON_GST"->"nonGstOutward";default->"outwardTaxable";};
                section.put(key,add(section.get(key),e.amounts()));
            }else if("PURCHASE".equals(e.direction())){
                if(e.reverseCharge()){section.put("inwardReverseCharge",add(section.get("inwardReverseCharge"),e.amounts()));pending=add(pending,e.amounts());continue;}
                String status=review.get(e.invoiceId());
                if(status==null && e.adjustment()){
                    var original=invoices.findById(e.invoiceId()).orElseThrow();
                    status=allDecisions.stream().filter(d->e.invoiceId().equals(d.getInvoiceId()) && Objects.equals(d.getInvoiceFingerprint(),fingerprint(original)))
                            .map(GSTItcDecision::getStatus).findFirst().orElse("PENDING");
                }
                if("ELIGIBLE".equals(status))available=add(available,e.amounts());
                else if("REVERSED".equals(status))reversed=add(reversed,e.amounts());
                else if("INELIGIBLE".equals(status))ineligible=add(ineligible,e.amounts());else pending=add(pending,e.amounts());
            }
        }
        // A negative adjustment reduces ITC; it is never converted into a positive credit.
        TaxAmounts net=available;
        available=add(available,reversed);
        TaxAmounts output=add(section.get("outwardTaxable"),section.get("zeroRated"));
        var plan=utilization.calculate(output,net,section.get("inwardReverseCharge"));
        Map<String,Object> result=new LinkedHashMap<>();result.put("period",period);result.put("gstin",r.getGstin());result.put("legalName",r.getLegalName());result.put("tradeName",r.getTradeName());
        result.put("state",r.getState());result.put("stateCode",r.getStateCode());
        result.put("registrationType",r.getRegistrationType()==null?"Not recorded":r.getRegistrationType().name());
        Map<String,Object> rows=new LinkedHashMap<>();section.forEach((k,v)->rows.put(k,row(v)));result.put("section31",rows);
        Map<String,TaxAmounts> interstateUnregistered=new TreeMap<>();
        boolean hasUnclassifiedRegisteredRecipient=false;
        for(var e:entries){
            if(!"SALES".equals(e.direction()) || !"TAXABLE".equals(e.supplyType())
                    || e.pos()==null || e.pos().isBlank() || e.pos().equals(r.getStateCode())) continue;
            if(e.partyGstin()==null || e.partyGstin().isBlank())
                interstateUnregistered.merge(e.pos(),e.amounts(),GSTReportDataService::add);
            else hasUnclassifiedRegisteredRecipient=true;
        }
        List<Map<String,Object>> section32=new ArrayList<>();
        interstateUnregistered.forEach((pos,amounts)->section32.add(Map.of(
                "recipientCategory","Unregistered persons","placeOfSupply",pos,
                "taxableValue",amounts.taxable(),"igst",amounts.igst())));
        result.put("section32",section32);
        result.put("section32RecipientClassificationComplete",!hasUnclassifiedRegisteredRecipient);
        Map<String,Map<String,TaxAmounts>> inwardSupplies=new LinkedHashMap<>();
        for(String type:List.of("EXEMPT","NIL_RATED","NON_GST")){
            inwardSupplies.put(type,new LinkedHashMap<>(Map.of("interState",zero(),"intraState",zero(),"unclassified",zero())));
        }
        for(var e:entries){
            if(!"PURCHASE".equals(e.direction()) || !inwardSupplies.containsKey(e.supplyType())) continue;
            String supplierState=e.partyStateCode();
            if((supplierState==null || supplierState.isBlank()) && e.partyGstin()!=null && e.partyGstin().length()>=2)
                supplierState=e.partyGstin().substring(0,2);
            String stateBucket=supplierState==null || supplierState.isBlank()?"unclassified"
                    :supplierState.equals(r.getStateCode())?"intraState":"interState";
            var byState=inwardSupplies.get(e.supplyType());
            byState.put(stateBucket,add(byState.get(stateBucket),e.amounts()));
        }
        Map<String,Object> section5=new LinkedHashMap<>();
        section5.put("compositionSuppliers",Map.of("available",false,"message","Supplier composition status is not recorded."));
        section5.put("exempt",amountsByState(inwardSupplies.get("EXEMPT")));
        section5.put("nilRated",amountsByState(inwardSupplies.get("NIL_RATED")));
        section5.put("nonGst",amountsByState(inwardSupplies.get("NON_GST")));
        result.put("section5",section5);
        result.put("section311",Map.of("available",false,"message","Section 9(5) supplies are not separately classified in source transactions."));
        result.put("section51",Map.of("available",false,"message","Interest and late-fee liabilities are not recorded in the GST ledger."));
        result.put("section4",Map.of("itcAvailable",row(available),"itcReversed",row(reversed),"netItc",row(net),"ineligibleItc",row(ineligible)));
        result.put("unreviewedInputTax",row(pending));result.put("utilization",plan);
        result.put("indicativeNetTax",Map.of("taxableValue",BigDecimal.ZERO,"igst",plan.cashRequired().get("igst"),"cgst",plan.cashRequired().get("cgst"),"sgst",plan.cashRequired().get("sgst"),"cess",plan.cashRequired().get("cess")));
        result.put("saleCount",data.invoices(m.atDay(1),m.atEndOfMonth(),r.getId()).stream().filter(i->"SALES".equals(i.getTransactionType())).count());
        result.put("purchaseCount",matches.size());result.put("matches",matches);
        Map<String,Object> filing=new LinkedHashMap<>();
        filingList().stream().filter(f->r.getGstin().equals(f.getGstin()) && period.equals(f.getPeriod()) && "GSTR3B".equals(f.getReturnType()))
                .findFirst().ifPresentOrElse(f->{filing.put("status","FILED_EXTERNALLY");filing.put("arn",f.getArn());filing.put("filingDate",f.getFilingDate());},
                        ()->filing.put("status","DRAFT_NOT_FILED"));
        result.put("filing",filing);
        result.put("payments",paymentList(period,r.getId()));
        var imported=statementLines(period,r.getId());
        var source=data.invoices(m.atDay(1),m.atEndOfMonth(),r.getId());
        result.put("unmatchedStatements",imported.stream().filter(s->source.stream().noneMatch(i->"PURCHASE".equals(i.getTransactionType())
                && eq(s.getSupplierGstin(),i.getSupplierGSTIN()) && eq(s.getInvoiceNumber(),i.getSupplierDocumentNumber()==null?i.getInvoiceNumber():i.getSupplierDocumentNumber())
                && s.getInvoiceDate().equals(i.getInvoiceDate()) && "INVOICE".equals(s.getDocumentType()))).toList());
        result.put("warnings",List.of("ITC is included only after an explicit eligible decision and exact eligible 2B match.",
                "Utilization uses this period's approved credit only; opening portal credit/cash balances are not assumed.",
                "Imports, ISD, RCM ITC, composition/UIN recipient types, section 9(5), interest and late fees are not separately classified in the available records.",
                "Confirm the applicable filing frequency and due date on the GST Portal before filing."));
        return result;
    }
    private Map<String,Object> amountsByState(Map<String,TaxAmounts> values){
        Map<String,Object> result=new LinkedHashMap<>();
        values.forEach((state,amounts)->result.put(state,Map.of("taxableValue",amounts.taxable())));
        return result;
    }
    private Map<String,BigDecimal> row(TaxAmounts a){return Map.of("taxableValue",a.taxable(),"igst",a.igst(),"cgst",a.cgst(),"sgst",a.sgst(),"cess",a.cess());}
    public List<GSTPayment> paymentList(String period,Long registrationId){
        month(period);String gstin=data.registration(registrationId).getGstin();return payments.findAllByTenantId(TenantContext.require()).stream().filter(v->gstin.equals(v.getGstin()) && period.equals(v.getPeriod())).toList();
    }
    @Transactional
    public GSTPayment payment(String period,Long registrationId,GSTPayment input){
        var m=month(period);open(m.atDay(1));String gstin=data.registration(registrationId).getGstin();
        if(input==null || input.getReference()==null || !input.getReference().trim().matches("[A-Za-z0-9/-]{5,100}") || input.getPaymentDate()==null)
            throw new IllegalArgumentException("Enter payment date and a valid portal payment reference");
        if(input.getPaymentDate().isAfter(LocalDate.now()))throw new IllegalArgumentException("Payment date cannot be in the future");
        var all=payments.findAllByTenantId(TenantContext.require());
        if(all.stream().anyMatch(v->v.getReference().equalsIgnoreCase(input.getReference().trim())))throw new IllegalArgumentException("Payment reference already recorded");
        BigDecimal total=BigDecimal.ZERO;for(var v:List.of(n(input.getIgst()),n(input.getCgst()),n(input.getSgst()),n(input.getCess()))){
            if(v.signum()<0 || v.scale()>2)throw new IllegalArgumentException("Payment amounts must be non-negative, at most 2 decimals");total=total.add(v);}
        if(total.signum()==0)throw new IllegalArgumentException("Payment amount must be positive");
        GSTPayment p=new GSTPayment();p.setGstin(gstin);p.setPeriod(period);p.setReference(input.getReference().trim());p.setPaymentDate(input.getPaymentDate());
        p.setIgst(n(input.getIgst()));p.setCgst(n(input.getCgst()));p.setSgst(n(input.getSgst()));p.setCess(n(input.getCess()));p.setRecordedBy(actor());p.setRecordedAt(LocalDateTime.now());payments.save(p);audit.record("GST_PAYMENT_EVIDENCE","GSTPayment",p.getId(),null,state(p));return p;
    }
    @Transactional
    public TaxPeriod createPeriod(String period){
        data.enabled();var m=month(period);return periods.findByDate(m.atDay(1)).orElseGet(()->{
            TaxPeriod p=new TaxPeriod();p.setDate(m.atDay(1));p.setStartDate(m.atDay(1));p.setEndDate(m.atEndOfMonth());p.setMonth(m.getMonthValue());
            int year=m.getMonthValue()>=4?m.getYear():m.getYear()-1;p.setFinancialYear(year+"-"+String.format("%02d",(year+1)%100));p.setGstReturnStatus("OPEN");return periods.save(p);});
    }
    public List<GSTReturn> declaredReturns(String period,Long registrationId) {
        var m=month(period);var r=data.registration(registrationId);int y=m.getMonthValue()>=4?m.getYear():m.getYear()-1;
        return returns.findAllByGstinAndFinancialYearAndMonth(r.getGstin(),y+"-"+String.format("%02d",(y+1)%100),m.getMonthValue());
    }
    @Transactional
    public GSTReturn importDeclaredReturn(String period,Long registrationId,GSTReturn input) {
        var m=month(period);var r=data.registration(registrationId);
        if(input==null)throw new IllegalArgumentException("Declared return totals are required");
        if(!declaredReturns(period,r.getId()).isEmpty())throw new IllegalArgumentException("Declared totals already exist for this GSTIN and month");
        var values=Arrays.asList(input.getOutwardTaxable(),input.getOutwardCGST(),input.getOutwardSGST(),input.getOutwardIGST(),input.getOutwardCess(),
                input.getInputCGST(),input.getInputSGST(),input.getInputIGST(),input.getInputCess(),input.getItcReversal(),input.getReverseCharge(),input.getTaxPayable(),input.getTaxPaid());
        if(values.stream().anyMatch(v->v==null || v.signum()<0 || v.scale()>2))throw new IllegalArgumentException("Provide all return totals as non-negative amounts with at most 2 decimals");
        GSTReturn result=new GSTReturn();int y=m.getMonthValue()>=4?m.getYear():m.getYear()-1;
        result.setGstin(r.getGstin());result.setFinancialYear(y+"-"+String.format("%02d",(y+1)%100));result.setMonth(m.getMonthValue());
        result.setOutwardTaxable(input.getOutwardTaxable());result.setOutwardCGST(input.getOutwardCGST());result.setOutwardSGST(input.getOutwardSGST());
        result.setOutwardIGST(input.getOutwardIGST());result.setOutwardCess(input.getOutwardCess());result.setInputCGST(input.getInputCGST());result.setInputSGST(input.getInputSGST());
        result.setInputIGST(input.getInputIGST());result.setInputCess(input.getInputCess());result.setItcReversal(input.getItcReversal());result.setReverseCharge(input.getReverseCharge());
        result.setTaxPayable(input.getTaxPayable());result.setTaxPaid(input.getTaxPaid());result.setStatus("DECLARED_EXTERNAL");returns.save(result);audit.record("GST_DECLARED_RETURN","GSTReturn",result.getId(),null,state(result));return result;
    }
    public List<Map<String,Object>> annualReconciliation(int year,Long registrationId) {
        if(year<2017 || year>9998)throw new IllegalArgumentException("Invalid financial year");
        var r=data.registration(registrationId);List<Map<String,Object>> rows=new ArrayList<>();
        for(int index=0;index<12;index++){
            var m=YearMonth.of(year,4).plusMonths(index);TaxAmounts books=zero();
            for(var e:data.entries(m.atDay(1),m.atEndOfMonth(),r.getId()))if("SALES".equals(e.direction()))books=add(books,e.amounts());
            var declared=declaredReturns(m.toString(),r.getId());Map<String,Object> row=new LinkedHashMap<>();
            row.put("period",m.toString());row.put("booksTaxable",books.taxable());row.put("booksTax",books.totalTax());
            if(declared.size()==1){var d=declared.get(0);BigDecimal declaredTax=n(d.getOutwardCGST()).add(n(d.getOutwardSGST())).add(n(d.getOutwardIGST())).add(n(d.getOutwardCess()));
                row.put("declaredTaxable",d.getOutwardTaxable());row.put("declaredTax",declaredTax);row.put("taxableDifference",books.taxable().subtract(n(d.getOutwardTaxable())));
                row.put("taxDifference",books.totalTax().subtract(declaredTax));row.put("taxPaid",d.getTaxPaid());row.put("status",equalTax(books,new TaxAmounts(n(d.getOutwardTaxable()),n(d.getOutwardCGST()),n(d.getOutwardSGST()),n(d.getOutwardIGST()),n(d.getOutwardCess())))?"MATCHED":"MISMATCH");
            }else row.put("status",declared.isEmpty()?"RETURN_TOTALS_MISSING":"DUPLICATE_RETURN_TOTALS");
            rows.add(row);
        }
        return rows;
    }
    public List<GSTFilingRecord> filingList(){data.enabled();return filings.findAllByTenantId(TenantContext.require());}
    public record FilingInput(String returnType,String arn,LocalDate filingDate,boolean confirmed){}
    @Transactional
    public GSTFilingRecord recordFiling(String period,Long registrationId,FilingInput input){
        var m=month(period);var r=data.registration(registrationId);
        if(input==null || !input.confirmed() || !Set.of("GSTR1","GSTR3B").contains(input.returnType()) || input.arn()==null
                || !input.arn().matches("[A-Za-z0-9]{15}") || input.filingDate()==null || input.filingDate().isAfter(LocalDate.now()))
            throw new IllegalArgumentException("Confirm the externally filed return, type, 15-character ARN and filing date");
        if(input.filingDate().isBefore(m.atEndOfMonth()))throw new IllegalArgumentException("Filing date cannot precede the end of the return period");
        if(filingList().stream().anyMatch(f->r.getGstin().equals(f.getGstin()) && period.equals(f.getPeriod()) && input.returnType().equals(f.getReturnType())))
            throw new IllegalArgumentException("Filed return already recorded; history is immutable");
        GSTFilingRecord f=new GSTFilingRecord();f.setGstin(r.getGstin());f.setPeriod(period);f.setReturnType(input.returnType());f.setArn(input.arn().toUpperCase());
        f.setFilingDate(input.filingDate());f.setRecordedBy(actor());f.setRecordedAt(LocalDateTime.now());
        Map<String,Object> snapshot=preparation(period,r.getId());
        try{f.setSnapshot(json.writeValueAsString(snapshot));}catch(Exception e){throw new IllegalStateException("Cannot save filing snapshot",e);}
        // Filing evidence does not imply that this application's calculation was submitted.
        TaxPeriod p=createPeriod(period);p.setLocked(true);p.setLockedAt(LocalDate.now());p.setLockedBy(actor());p.setGstReturnStatus("FILED_EXTERNALLY");periods.save(p);
        filings.save(f);audit.record("GST_EXTERNAL_FILING","GSTFilingRecord",f.getId(),null,state(f));return f;
    }
}
