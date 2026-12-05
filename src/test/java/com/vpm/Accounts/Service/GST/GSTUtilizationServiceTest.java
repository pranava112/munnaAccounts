package com.vpm.Accounts.Service.GST;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import com.vpm.Accounts.DTO.GST.ReportDtos.TaxAmounts;
import static org.junit.jupiter.api.Assertions.*;

class GSTUtilizationServiceTest {
    private final GSTUtilizationService service=new GSTUtilizationService();
    private TaxAmounts amounts(String igst,String cgst,String sgst,String cess){return new TaxAmounts(BigDecimal.ZERO,new BigDecimal(cgst),new BigDecimal(sgst),new BigDecimal(igst),new BigDecimal(cess));}
    @Test void exhaustsIgstBeforeUsingStateCredits(){
        var result=service.calculate(amounts("100","80","80","0"),amounts("200","20","20","0"),amounts("0","0","0","0"));
        assertEquals(0,result.cashRequired().get("sgst").compareTo(new BigDecimal("40")));
        assertEquals(0,result.creditRemaining().get("cgst").compareTo(new BigDecimal("20")));
        assertEquals(0,result.creditUsed().get("igst").get("cgst").compareTo(new BigDecimal("80")));
    }
    @Test void neverCrossUsesCgstForSgstOrGstForCess(){
        var result=service.calculate(amounts("0","0","100","5"),amounts("0","200","0","0"),amounts("0","0","0","0"));
        assertEquals(new BigDecimal("100"),result.cashRequired().get("sgst"));
        assertEquals(new BigDecimal("5"),result.cashRequired().get("cess"));
    }
    @Test void reverseChargeIsCashOnly(){
        var result=service.calculate(amounts("0","0","0","0"),amounts("100","0","0","0"),amounts("30","0","0","0"));
        assertEquals(new BigDecimal("30"),result.cashRequired().get("igst"));
        assertEquals(new BigDecimal("100"),result.creditRemaining().get("igst"));
    }
    @Test void negativeItcAdjustmentCreatesLiability(){
        var result=service.calculate(amounts("0","0","0","0"),amounts("-18","0","0","0"),amounts("0","0","0","0"));
        assertEquals(new BigDecimal("18"),result.cashRequired().get("igst"));
    }
}
