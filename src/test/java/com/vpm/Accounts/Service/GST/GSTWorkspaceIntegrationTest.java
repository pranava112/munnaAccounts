package com.vpm.Accounts.Service.GST;

import com.vpm.Accounts.Entity.GST.*;
import com.vpm.Accounts.Entity.CreditDebitNote;
import com.vpm.Accounts.Enum.*;
import com.vpm.Accounts.Repository.GST.*;
import com.vpm.Accounts.security.TenantContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class GSTWorkspaceIntegrationTest {
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;
    @Autowired GSTComplianceService workspace;
    @Autowired GSTAdvancedReportService reports;
    @Autowired GSTRegisterService registers;
    @Autowired TaxApiService tax;
    @Autowired TaxInvoiceRepository invoices;
    @Autowired GSTRegistrationRepository registrations;
    @Autowired TenantTaxSettingsRepository settings;
    @Autowired GSTStatementLineRepository statements;
    @Autowired CreditDebitNoteRepository notes;
    @Autowired ObjectMapper json;
    @Autowired com.vpm.Accounts.Repository.ProductRepository products;
    @Autowired com.vpm.Accounts.Repository.AccountRepository accounts;
    @Autowired TaxRateService rateMaster;
    private GSTRegistration company;
    private TaxInvoice sale,purchase;
    private BigDecimal n(String value){return new BigDecimal(value);}
    private com.vpm.Accounts.DTO.GST.ReportDtos.AnnualRow annualRow(
            com.vpm.Accounts.DTO.GST.ReportDtos.AnnualDraft draft,String tableNumber,String code){
        return draft.tables().stream().filter(table->table.number().equals(tableNumber)).findFirst().orElseThrow()
                .rows().stream().filter(row->row.code().equals(code)).findFirst().orElseThrow();
    }
    @BeforeEach void tenant(){TenantContext.set(771L);}
    @AfterEach void clear(){TenantContext.clear();}
    private void fixture(){
        TenantTaxSettings s=new TenantTaxSettings();s.setGstEnabled(true);settings.save(s);
        company=new GSTRegistration();company.setGstin("29ABCDE1234F1Z5");company.setLegalName("Test company");company.setStateCode("29");company.setActive(true);registrations.save(company);
        sale=invoice("SALES","SALE-1","1000","90","90");purchase=invoice("PURCHASE","PUR-1","500","45","45");
        purchase.setSupplierDocumentNumber("SUP-1");invoices.save(purchase);em.flush();
    }
    private TaxInvoice invoice(String direction,String number,String taxable,String cgst,String sgst){
        TaxInvoice i=new TaxInvoice();i.setInvoiceNumber(number);i.setInvoiceDate(LocalDate.of(2026,9,5));i.setTransactionType(direction);i.setCustomerName("Test party");
        i.setSupplierGSTIN("SALES".equals(direction)?company.getGstin():"29AAAAA1234A1Z5");i.setCustomerGSTIN("PURCHASE".equals(direction)?company.getGstin():"29BBBBB1234B1Z5");
        i.setCustomerStateCode("29");i.setPlaceOfSupply("29");i.setStatus(InvoiceStatus.CONFIRMED);i.setTaxableAmount(n(taxable));i.setCgst(n(cgst));i.setSgst(n(sgst));i.setIgst(BigDecimal.ZERO);i.setCess(BigDecimal.ZERO);
        i.setTotalTax(n(cgst).add(n(sgst)));i.setGrandTotal(n(taxable).add(i.getTotalTax()));
        TaxInvoiceLine l=new TaxInvoiceLine();l.setInvoice(i);l.setDescription("Item");l.setHsnSacCode("1001");l.setQuantity(BigDecimal.ONE);l.setRate(n(taxable));l.setTaxableAmount(n(taxable));l.setGstRate(n("18"));l.setCessRate(BigDecimal.ZERO);l.setCgst(n(cgst));l.setSgst(n(sgst));l.setIgst(BigDecimal.ZERO);l.setCess(BigDecimal.ZERO);i.setLines(List.of(l));return invoices.save(i);
    }
    private void setAmounts(TaxInvoice invoice,String taxable,String cgst,String sgst,String igst){
        BigDecimal taxableAmount=n(taxable),centralTax=n(cgst),stateTax=n(sgst),integratedTax=n(igst);
        BigDecimal totalTax=centralTax.add(stateTax).add(integratedTax);
        invoice.setTaxableAmount(taxableAmount);invoice.setCgst(centralTax);invoice.setSgst(stateTax);invoice.setIgst(integratedTax);
        invoice.setTotalTax(totalTax);invoice.setGrandTotal(taxableAmount.add(totalTax));
        TaxInvoiceLine line=invoice.getLines().get(0);line.setTaxableAmount(taxableAmount);line.setCgst(centralTax);line.setSgst(stateTax);line.setIgst(integratedTax);
    }
    private GSTStatementLine statement(String cgst){
        GSTStatementLine l=new GSTStatementLine();l.setSupplierGstin(purchase.getSupplierGSTIN());l.setInvoiceNumber("SUP-1");l.setInvoiceDate(purchase.getInvoiceDate());
        l.setTaxableAmount(n("500"));l.setCgst(n(cgst));l.setSgst(n("45"));l.setIgst(BigDecimal.ZERO);l.setCess(BigDecimal.ZERO);l.setEligible(true);return l;
    }
    @Test void unreviewedPurchaseTaxNeverReducesPayable(){tx.executeWithoutResult(status->{status.setRollbackOnly();fixture();
        var report=json.valueToTree(workspace.preparation("2026-09",company.getId()));
        assertEquals(0,n("90").compareTo(report.at("/utilization/cashRequired/cgst").decimalValue()));
        assertEquals(0,report.at("/section4/netItc/cgst").decimalValue().signum());
        assertEquals("MISSING_IN_2B",report.at("/matches/0/matchStatus").asText());
    });}
    @Test void gstr3bGroupsClassifiedAndHeaderOnlySales(){tx.executeWithoutResult(status->{status.setRollbackOnly();fixture();
        sale.setSupplyType("TAXABLE");
        TaxInvoice zeroRated=invoice("SALES","ZERO-1","200","0","0");
        zeroRated.setSupplyType("ZERO_RATED");
        TaxInvoice nilRated=invoice("SALES","NIL-1","100","0","0");
        nilRated.setSupplyType("NIL_RATED");
        TaxInvoice exempt=invoice("SALES","EXEMPT-1","150","0","0");
        exempt.setSupplyType("EXEMPT");
        TaxInvoice nonGst=invoice("SALES","NON-GST-1","50","0","0");
        nonGst.setSupplyType("NON_GST");
        TaxInvoice headerOnly=invoice("SALES","NON-GST-2","25","0","0");
        headerOnly.setSupplyType("NON_GST");
        headerOnly.setLines(List.of());
        TaxInvoice exemptPurchase=invoice("PURCHASE","EXEMPT-PUR-1","40","0","0");
        exemptPurchase.setSupplyType("EXEMPT");
        exemptPurchase.setSupplierStateCode("06");
        invoices.saveAll(List.of(zeroRated,nilRated,exempt,nonGst,headerOnly,exemptPurchase));em.flush();

        var report=json.valueToTree(workspace.preparation("2026-09",company.getId()));
        assertEquals(0,n("1000").compareTo(report.at("/section31/outwardTaxable/taxableValue").decimalValue()));
        assertEquals(0,n("90").compareTo(report.at("/section31/outwardTaxable/cgst").decimalValue()));
        assertEquals(0,n("90").compareTo(report.at("/section31/outwardTaxable/sgst").decimalValue()));
        assertEquals(0,n("200").compareTo(report.at("/section31/zeroRated/taxableValue").decimalValue()));
        assertEquals(0,n("250").compareTo(report.at("/section31/nilExempt/taxableValue").decimalValue()));
        assertEquals(0,n("75").compareTo(report.at("/section31/nonGstOutward/taxableValue").decimalValue()));
        assertEquals(0,n("40").compareTo(report.at("/section5/exempt/interState/taxableValue").decimalValue()));
        assertFalse(report.at("/section311/available").asBoolean());
        assertFalse(report.at("/section51/available").asBoolean());
        assertEquals("DRAFT_NOT_FILED",report.at("/filing/status").asText());
        var annual=reports.annualDraft(2026,company.getId());
        annual.tables().forEach(table->table.rows().forEach(row->assertEquals(
                table.columns().size(),row.cells().size(),"Table "+table.number()+" row "+row.code())));
        assertEquals(0,n("150").compareTo(annualRow(annual,"5","D").cells().get(0).amount()));
        assertEquals(0,n("100").compareTo(annualRow(annual,"5","E").cells().get(0).amount()));
        assertEquals(0,n("75").compareTo(annualRow(annual,"5","F").cells().get(0).amount()));
        assertEquals(0,n("225").compareTo(annualRow(annual,"5","Custom").cells().get(0).amount()));
        assertEquals("NOT_RECORDED",annualRow(annual,"6","A").status());
        assertEquals("NOT_RECORDED",annualRow(annual,"6","A").cells().get(1).availability());
    });}
    @Test void exactStatementAndExplicitReviewPermitCredit(){tx.executeWithoutResult(status->{status.setRollbackOnly();fixture();
        workspace.importStatement("2026-09",company.getId(),List.of(statement("45")));
        workspace.review(purchase.getId(),new GSTComplianceService.Review("ELIGIBLE","Invoice and eligibility verified"));
        var report=json.valueToTree(workspace.preparation("2026-09",company.getId()));
        assertEquals(0,n("45").compareTo(report.at("/utilization/cashRequired/cgst").decimalValue()));
        assertEquals(0,n("45").compareTo(report.at("/section4/netItc/cgst").decimalValue()));
    });}
    @Test void mismatchedStatementCannotBeApproved(){tx.executeWithoutResult(status->{status.setRollbackOnly();fixture();
        workspace.importStatement("2026-09",company.getId(),List.of(statement("44")));
        assertThrows(IllegalArgumentException.class,()->workspace.review(purchase.getId(),new GSTComplianceService.Review("ELIGIBLE","Review")));
    });}
    @Test void changedInvoiceInvalidatesPriorApproval(){tx.executeWithoutResult(status->{status.setRollbackOnly();fixture();
        workspace.importStatement("2026-09",company.getId(),List.of(statement("45")));
        workspace.review(purchase.getId(),new GSTComplianceService.Review("ELIGIBLE","Verified"));
        purchase.getLines().get(0).setQuantity(n("2"));em.flush();
        var report=json.valueToTree(workspace.preparation("2026-09",company.getId()));
        assertEquals("STALE",report.at("/matches/0/decision").asText());assertEquals(0,report.at("/section4/netItc/cgst").decimalValue().signum());
    });}
    @Test void reportsAndRegisterIncludePriorPeriodInvoiceNote(){tx.executeWithoutResult(status->{status.setRollbackOnly();fixture();
        sale.setInvoiceDate(LocalDate.of(2026,8,1));
        CreditDebitNote note=new CreditDebitNote();note.setNoteNumber("CN-1");note.setNoteDate(LocalDate.of(2026,9,10));note.setOriginalInvoiceId(sale.getId());note.setTransactionType("SALES");note.setNoteType(NoteType.CREDIT_NOTE);note.setStatus(InvoiceStatus.CONFIRMED);
        CreditDebitNoteLine l=new CreditDebitNoteLine();l.setProductId(123L);l.setOriginalInvoiceLineId(sale.getLines().get(0).getId());l.setHsnSacCode("1001");l.setQuantity(n("0.1"));l.setGstRate(n("18"));l.setTaxableAmount(n("100"));l.setCgst(n("9"));l.setSgst(n("9"));l.setIgst(BigDecimal.ZERO);l.setCess(BigDecimal.ZERO);note.setLines(List.of(l));notes.save(note);em.flush();
        var summary=reports.gstSummary(LocalDate.of(2026,9,1),LocalDate.of(2026,9,30));assertEquals(0,n("-100").compareTo(summary.netOutput().taxable()));
        var register=registers.get(LocalDate.of(2026,9,1),LocalDate.of(2026,9,30),company.getId(),"SALES");assertEquals(1,register.rows().size());assertEquals(0,n("-118").compareTo(register.totals().invoiceValue()));
    });}
    @Test void purchaseCreditNoteIsAppliedToNetInputAndAnnualRegistrationIsResolved(){tx.executeWithoutResult(status->{status.setRollbackOnly();fixture();
        purchase.setInvoiceDate(LocalDate.of(2026,8,1));em.flush();
        CreditDebitNote note=new CreditDebitNote();note.setNoteNumber("PCN-1");note.setNoteDate(LocalDate.of(2026,9,10));note.setOriginalInvoiceId(purchase.getId());note.setTransactionType("PURCHASE");note.setNoteType(NoteType.CREDIT_NOTE);note.setStatus(InvoiceStatus.CONFIRMED);
        CreditDebitNoteLine l=new CreditDebitNoteLine();l.setProductId(123L);l.setOriginalInvoiceLineId(purchase.getLines().get(0).getId());l.setHsnSacCode("1001");l.setQuantity(n("0.1"));l.setGstRate(n("18"));l.setTaxableAmount(n("100"));l.setCgst(n("9"));l.setSgst(n("9"));l.setIgst(BigDecimal.ZERO);l.setCess(BigDecimal.ZERO);note.setLines(List.of(l));notes.save(note);em.flush();
        var summary=reports.gstSummary(LocalDate.of(2026,9,1),LocalDate.of(2026,9,30),company.getId());
        assertEquals(0,n("100").compareTo(summary.purchaseReturns().taxable()));
        assertEquals(0,n("-100").compareTo(summary.netInput().taxable()));
        var draft=reports.annualDraft(2026,company.getId());
        assertEquals(company.getGstin(),draft.gstin());
        assertEquals(company.getLegalName(),draft.legalName());
        assertEquals(company.getId(),draft.registrationId());
    });}

    @Test void advancedReportsStayRegistrationScopedAndShowUnclassifiedSales(){tx.executeWithoutResult(status->{status.setRollbackOnly();fixture();
        sale.getLines().get(0).setHsnSacCode("UNMAPPED-TEST-CODE");
        GSTRegistration second=new GSTRegistration();second.setGstin("27ABCDE1234F1Z5");second.setLegalName("Second company");second.setStateCode("27");second.setActive(true);registrations.save(second);
        TaxInvoice secondSale=invoice("SALES","SALE-SECOND","250","22.5","22.5");
        secondSale.setSupplierGSTIN(second.getGstin());invoices.save(secondSale);em.flush();

        var firstSummary=reports.gstSummary(LocalDate.of(2026,9,1),LocalDate.of(2026,9,30),company.getId());
        var secondSummary=reports.gstSummary(LocalDate.of(2026,9,1),LocalDate.of(2026,9,30),second.getId());
        assertEquals(0,n("1000").compareTo(firstSummary.sales().taxable()));
        assertEquals(0,n("250").compareTo(secondSummary.sales().taxable()));
        var gstr1=tax.gstr1(LocalDate.of(2026,9,1),LocalDate.of(2026,9,30),company.getId());
        assertEquals(0,n("1000").compareTo(gstr1.getTotalTaxableAmount()));
        var purchaseRegister=registers.get(LocalDate.of(2026,9,1),LocalDate.of(2026,9,30),company.getId(),"PURCHASE");
        assertEquals(0,n("500").compareTo(purchaseRegister.totals().taxableValue()));
        var annual=reports.annualDraft(2026,company.getId());
        assertEquals(0,n("1000").compareTo(annual.annualSummary().sales().taxable()));
        var scopedRegister=registers.get(LocalDate.of(2026,9,1),LocalDate.of(2026,9,30),second.getId(),"SALES");
        assertEquals(1,scopedRegister.rows().size());
        assertEquals(0,n("250").compareTo(scopedRegister.totals().taxableValue()));
        var hsnRows=reports.salesByCode(LocalDate.of(2026,9,1),LocalDate.of(2026,9,30),"HSN",company.getId());
        assertEquals(1,hsnRows.size());
        assertTrue(hsnRows.get(0).code().startsWith("UNCLASSIFIED"));
    });}

    @Test void gstr1PreparationSummarySeparatesCategoriesAndCountsB2csInvoices(){tx.executeWithoutResult(status->{status.setRollbackOnly();fixture();
        setAmounts(sale,"4000","90","90","0");
        for(int index=2;index<=5;index++) invoice("SALES","B2B-"+index,"4000","90","90");
        TaxInvoice sixth=invoice("SALES","B2B-6","6575","123.13","123.12");
        TaxInvoice b2cl=invoice("SALES","B2CL-1","100001","0","0");
        b2cl.setCustomerGSTIN(null);b2cl.setCustomerStateCode("27");b2cl.setPlaceOfSupply("27");
        b2cl.setIgst(n("18000.18"));b2cl.setTotalTax(n("18000.18"));b2cl.setGrandTotal(n("118001.18"));
        TaxInvoice b2cs=invoice("SALES","B2CS-1","800","0","0");
        b2cs.setCustomerGSTIN(null);b2cs.setCustomerStateCode("29");b2cs.setPlaceOfSupply("29");
        TaxInvoice export=invoice("SALES","EXPORT-1","10000","0","0");
        export.setCustomerGSTIN(null);export.setCustomerStateCode("96");export.setPlaceOfSupply("96");
        invoices.saveAll(List.of(sixth,b2cl,b2cs,export));em.flush();

        CreditDebitNote credit=new CreditDebitNote();credit.setNoteNumber("CN-1");
        credit.setNoteDate(LocalDate.of(2026,9,15));credit.setOriginalInvoiceId(sale.getId());
        credit.setTransactionType("SALES");credit.setNoteType(NoteType.CREDIT_NOTE);
        credit.setStatus(InvoiceStatus.CONFIRMED);credit.setTaxableAmount(n("300"));
        credit.setCgst(n("7.50"));credit.setSgst(n("7.50"));credit.setIgst(BigDecimal.ZERO);
        credit.setCess(BigDecimal.ZERO);credit.setTotal(n("315"));notes.save(credit);em.flush();

        var summary=tax.gstr1(LocalDate.of(2026,9,1),LocalDate.of(2026,9,30),company.getId());
        var b2b=summary.getPreparationSummary().get(0);
        var largeConsumer=summary.getPreparationSummary().get(1);
        var smallConsumer=summary.getPreparationSummary().get(2);
        var exports=summary.getPreparationSummary().get(3);
        var credits=summary.getPreparationSummary().get(4);
        var net=summary.getPreparationSummary().get(6);
        assertEquals(6,b2b.documents());
        assertEquals(0,n("26575").compareTo(b2b.taxableAmount()));
        assertEquals(0,n("573.13").compareTo(b2b.cgst()));
        assertEquals(0,n("573.12").compareTo(b2b.sgst()));
        assertEquals(1,largeConsumer.documents());
        assertEquals(1,smallConsumer.documents());
        assertEquals(1,exports.documents());
        assertEquals(1,credits.documents());
        assertEquals(0,n("137076").compareTo(net.taxableAmount()));
        assertEquals(0,n("565.63").compareTo(net.cgst()));
        assertEquals(0,n("565.62").compareTo(net.sgst()));
    });}

    @Test void pastedVoucherAmountsReconcileAcrossGstWorkpapers(){tx.executeWithoutResult(status->{status.setRollbackOnly();fixture();
        setAmounts(sale,"5500","46.25","46.25","0");
        setAmounts(purchase,"2850","0","0","45");
        invoice("SALES","SALE-600","600","15","15");
        invoice("PURCHASE","PUR-8000","8000","200","200");em.flush();

        var gstr1=tax.gstr1(LocalDate.of(2026,9,1),LocalDate.of(2026,9,30),company.getId());
        assertEquals(0,n("6100").compareTo(gstr1.getTotalTaxableAmount()));
        assertEquals(0,n("61.25").compareTo(gstr1.getTotalCgst()));
        assertEquals(0,n("61.25").compareTo(gstr1.getTotalSgst()));
        var salesRegister=registers.get(LocalDate.of(2026,9,1),LocalDate.of(2026,9,30),company.getId(),"SALES");
        var purchaseRegister=registers.get(LocalDate.of(2026,9,1),LocalDate.of(2026,9,30),company.getId(),"PURCHASE");
        assertEquals(0,n("6100").compareTo(salesRegister.totals().taxableValue()));
        assertEquals(0,n("10850").compareTo(purchaseRegister.totals().taxableValue()));
        assertEquals(0,n("45").compareTo(purchaseRegister.totals().integratedTaxAmount()));
        assertEquals(0,n("200").compareTo(purchaseRegister.totals().centralTaxAmount()));
        assertEquals(0,n("200").compareTo(purchaseRegister.totals().stateUtTaxAmount()));
        var gstr3b=json.valueToTree(workspace.preparation("2026-09",company.getId()));
        assertEquals(0,n("6100").compareTo(gstr3b.at("/section31/outwardTaxable/taxableValue").decimalValue()));
        assertEquals(0,n("61.25").compareTo(gstr3b.at("/section31/outwardTaxable/cgst").decimalValue()));
        assertEquals(0,n("61.25").compareTo(gstr3b.at("/section31/outwardTaxable/sgst").decimalValue()));
        assertEquals(0,gstr3b.at("/section4/netItc/cgst").decimalValue().signum());
        var annual=reports.annualDraft(2026,company.getId());
        var table4b=annualRow(annual,"4","B");
        assertEquals(0,n("6100").compareTo(table4b.cells().get(0).amount()));
        assertEquals(0,n("61.25").compareTo(table4b.cells().get(1).amount()));
        assertEquals(0,n("61.25").compareTo(table4b.cells().get(2).amount()));
        var table17=annual.tables().stream().filter(table->table.number().equals("17")).findFirst().orElseThrow();
        assertEquals(0,n("6100").compareTo(table17.rows().get(0).cells().get(2).amount()));
        var table18=annual.tables().stream().filter(table->table.number().equals("18")).findFirst().orElseThrow();
        assertEquals(0,n("10850").compareTo(table18.rows().get(0).cells().get(2).amount()));
        assertEquals("NOT_RECORDED",table18.rows().get(0).cells().get(0).availability());
    });}

    @Test void table18UsesProductUqcAndKeepsDifferentUnitsInSeparateRows(){tx.executeWithoutResult(status->{status.setRollbackOnly();fixture();
        var numbers=new com.vpm.Accounts.Entity.Product();
        numbers.setName("Books by number");numbers.setGstUqc("NOS");numbers.setHsnSacCode("1001");
        numbers=products.save(numbers);
        purchase.getLines().get(0).setProductId(numbers.getId());

        var kilograms=new com.vpm.Accounts.Entity.Product();
        kilograms.setName("Books by weight");kilograms.setGstUqc("KGS");kilograms.setHsnSacCode("1001");
        kilograms=products.save(kilograms);
        TaxInvoice otherPurchase=invoice("PURCHASE","PUR-UQC-2","300","27","27");
        otherPurchase.getLines().get(0).setProductId(kilograms.getId());
        otherPurchase.getLines().get(0).setHsnSacCode("1001");
        invoices.save(otherPurchase);em.flush();

        var table18=reports.annualDraft(2026,company.getId()).tables().stream()
                .filter(table->table.number().equals("18")).findFirst().orElseThrow();
        assertEquals(2,table18.rows().size());
        var numberRow=table18.rows().stream().filter(row->"NOS".equals(row.cells().get(0).text())).findFirst().orElseThrow();
        var kilogramRow=table18.rows().stream().filter(row->"KGS".equals(row.cells().get(0).text())).findFirst().orElseThrow();
        assertEquals("RECORDED",numberRow.status());
        assertEquals("RECORDED",kilogramRow.status());
        assertEquals(0,n("500").compareTo(numberRow.cells().get(2).amount()));
        assertEquals(0,n("300").compareTo(kilogramRow.cells().get(2).amount()));
    });}

    @Test void withholdingReportsCaptureTdsDirectionAndQuarterlyForm27EqData(){tx.executeWithoutResult(status->{status.setRollbackOnly();fixture();
        var tcsInput=new com.vpm.Accounts.DTO.GST.TaxCalculationRequest();
        tcsInput.setTransactionDate(LocalDate.of(2026,4,10));tcsInput.setReference("TCS-INV-1");
        tcsInput.setPartyName("TCS buyer");tcsInput.setPartyPan("ABCDE1234F");tcsInput.setPartyCategory("Company");
        tcsInput.setSection("206C(1H)");tcsInput.setCollectorTan("ABCD12345E");
        tcsInput.setAmount(n("10000"));tcsInput.setRate(n("0.1"));tcsInput.setTaxDeposited(n("10"));
        tcsInput.setChallanDate(LocalDate.of(2026,4,15));tcsInput.setChallanBsrCode("1234567");
        tcsInput.setChallanSerialNumber("00001");
        var tcs=tax.calculateWithholding("TCS",tcsInput);
        assertEquals("COLLECTED",tcs.getDirection());
        var form27eq=tax.form27EqWorkpaper(LocalDate.of(2026,4,1),LocalDate.of(2026,6,30));
        assertEquals(1,form27eq.transactionCount());
        assertEquals(0,n("10").compareTo(form27eq.taxAmount()));
        assertEquals("READY_FOR_REVIEW",form27eq.status());

        var tdsInput=new com.vpm.Accounts.DTO.GST.TaxCalculationRequest();
        tdsInput.setTransactionDate(LocalDate.of(2026,4,11));tdsInput.setReference("TDS-INV-1");
        tdsInput.setPartyName("TDS customer");tdsInput.setPartyPan("BCDEF2345G");
        tdsInput.setPartyCategory("Company");
        tdsInput.setSection("194C");tdsInput.setCollectorTan("ABCD12345E");
        tdsInput.setDirection("RECEIVABLE");tdsInput.setAmount(n("1000"));tdsInput.setRate(n("10"));
        tdsInput.setTaxDeposited(n("100"));tdsInput.setCreditReference("26AS-REF-1");
        tax.calculateWithholding("TDS",tdsInput);
        var receivable=tax.tdsWorkpaper("RECEIVABLE",LocalDate.of(2026,4,1),LocalDate.of(2026,4,30));
        assertEquals(1,receivable.transactionCount());
        assertEquals(0,n("100").compareTo(receivable.taxDeposited()));
        assertEquals("READY_FOR_REVIEW",receivable.status());
    });}
    
    @Test void recordedFilingLocksSourceMutationsAndCannotBeUnlocked(){tx.executeWithoutResult(status->{status.setRollbackOnly();fixture();
        sale.setSourceType("SALE");sale.setSourceId(123L);em.flush();
        workspace.recordFiling("2026-09",company.getId(),new GSTComplianceService.FilingInput("GSTR1","AA1234567890123",LocalDate.of(2026,10,5),true));
        assertThrows(RuntimeException.class,()->tax.cancelSourceInvoice("SALE",123L));
        var p=tax.periods().get(0);assertTrue(p.isLocked());assertThrows(RuntimeException.class,()->tax.setPeriodLocked(p.getId(),false));
    });}
    @Test void statementReimportUpdatesInsteadOfDuplicating(){tx.executeWithoutResult(status->{status.setRollbackOnly();fixture();
        workspace.importStatement("2026-09",company.getId(),List.of(statement("45")));workspace.importStatement("2026-09",company.getId(),List.of(statement("44")));em.flush();
        assertEquals(1,workspace.statementLines("2026-09",company.getId()).size());assertEquals(0,n("44").compareTo(workspace.statementLines("2026-09",company.getId()).get(0).getCgst()));
    });}
    @Test void portalFilingAndLiveGatewayCallsAreExplicitlyUnavailableByDefault(){tx.executeWithoutResult(status->{
        status.setRollbackOnly();fixture();var gateway=workspace.gateway();
        assertFalse(Boolean.TRUE.equals(gateway.get("configured")));
        assertFalse(Boolean.TRUE.equals(gateway.get("liveActionsEnabled")));
        assertFalse(Boolean.TRUE.equals(gateway.get("returnFilingAvailable")));
        assertEquals("PREPARATION_ONLY",gateway.get("mode"));
    });}
    @Test void outboundEInvoiceCallIsBlockedByDefault(){tx.executeWithoutResult(status->{
        status.setRollbackOnly();fixture();
        var error=assertThrows(org.springframework.web.server.ResponseStatusException.class,
                ()->tax.generateEInvoice(sale.getId()));
        assertEquals(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,error.getStatusCode());
        assertTrue(error.getReason().contains("Live GST gateway calls are disabled"));
    });}

    @Test void tinyDiscountedLinesHaveNoNegativeRemainders(){tx.executeWithoutResult(status->{status.setRollbackOnly();fixture();
        var party=new com.vpm.Accounts.Entity.Account();party.setName("Quote customer");party.setType(com.vpm.Accounts.Entity.AccountType.DEBTORS);party.setStateCode("29");accounts.save(party);
        var product=new com.vpm.Accounts.Entity.Product();product.setName("Small item");product.setSellingPrice(n("0.01"));product.setHsnSacCode("1001");product.setGstRate(BigDecimal.ZERO);product.setActive(true);products.save(product);
        var line=new TaxApiService.QuoteLine(product.getId(),1,n("0.01"));
        var result=tax.quote(new TaxApiService.QuoteRequest("SALES",company.getId(),LocalDate.of(2026,9,5),party.getName(),n("0.03"),true,"FIXED",n("0.03"),false,List.of(line,line,line,line,line,line,line)));
        assertEquals(0,n("0.04").compareTo(result.getGrandTotal()));assertTrue(result.getLines().stream().allMatch(l->l.getTaxableAmount().signum()>=0));
    });}

    @Test void effectiveRatesApplyByVoucherDateAndCannotOverlap(){tx.executeWithoutResult(status->{status.setRollbackOnly();fixture();
        TaxRate a=new TaxRate();a.setHsnSacCode("1001");a.setRate(n("5"));a.setCessRate(BigDecimal.ZERO);a.setEffectiveFrom(LocalDate.of(2026,1,1));a.setEffectiveTo(LocalDate.of(2026,8,31));rateMaster.create(a);
        TaxRate b=new TaxRate();b.setHsnSacCode("1001");b.setRate(n("18"));b.setCessRate(BigDecimal.ZERO);b.setEffectiveFrom(LocalDate.of(2026,9,1));rateMaster.create(b);
        assertEquals(0,n("5").compareTo(rateMaster.effective("1001",LocalDate.of(2026,8,31)).orElseThrow().getRate()));
        assertEquals(0,n("18").compareTo(rateMaster.effective("1001",LocalDate.of(2026,9,1)).orElseThrow().getRate()));
        assertThrows(IllegalArgumentException.class,()->rateMaster.create(b));
    });}

    @Test void productSupplyTypesUseTheirOwnRatesForSalesAndPurchases(){tx.executeWithoutResult(status->{status.setRollbackOnly();fixture();
        var party=new com.vpm.Accounts.Entity.Account();party.setName("Supply type transaction party");party.setType(com.vpm.Accounts.Entity.AccountType.DEBTORS);party.setStateCode("29");accounts.save(party);
        TaxRate rate=new TaxRate();rate.setHsnSacCode("1001");rate.setRate(n("18"));rate.setCessRate(n("2"));rate.setEffectiveFrom(LocalDate.of(2026,1,1));rateMaster.create(rate);
        var product=new com.vpm.Accounts.Entity.Product();product.setName("Supply type item");product.setSellingPrice(n("100"));product.setHsnSacCode("1001");product.setGstRate(BigDecimal.ZERO);product.setCessRate(BigDecimal.ZERO);product.setActive(true);products.save(product);
        for(String transactionType:List.of("SALES","PURCHASE")){
            product.setGstSupplyType("TAXABLE");product.setHsnSacCode("1001");products.save(product);
            var taxable=tax.quote(new TaxApiService.QuoteRequest(transactionType,company.getId(),LocalDate.of(2026,9,5),party.getName(),BigDecimal.ZERO,false,"PERCENTAGE",BigDecimal.ZERO,false,
                    List.of(new TaxApiService.QuoteLine(product.getId(),1,n("100")))));
            assertEquals(0,n("20").compareTo(taxable.getTotalTax()));
            for(String supplyType:List.of("ZERO_RATED","NIL_RATED","EXEMPT","NON_GST")){
                product.setGstSupplyType(supplyType);product.setHsnSacCode(null);products.save(product);
                var quote=tax.quote(new TaxApiService.QuoteRequest(transactionType,company.getId(),LocalDate.of(2026,9,5),party.getName(),BigDecimal.ZERO,false,"PERCENTAGE",BigDecimal.ZERO,false,
                        List.of(new TaxApiService.QuoteLine(product.getId(),1,n("100")))));
                assertEquals(0,quote.getTotalTax().signum(),transactionType+" "+supplyType);
                assertEquals(0,quote.getLines().get(0).getGstRate().signum(),transactionType+" "+supplyType);
                assertEquals(0,quote.getLines().get(0).getCessRate().signum(),transactionType+" "+supplyType);
            }
        }
    });}

    @Test void salesCommissionAdjustmentIsNotCollectibleAgain(){
        var bill=new com.vpm.Accounts.Entity.Sale();bill.setGrandTotal(n("118"));bill.setCommissionAmount(n("5"));bill.setCashPaid(n("113"));
        assertEquals(0,bill.getOutstandingAmount().signum());
    }
}
