package com.vpm.Accounts.Controller.GST;
import com.vpm.Accounts.Service.GST.GSTComplianceService;
import com.vpm.Accounts.Entity.GST.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController
@RequestMapping("/api/tax/workspace")
public class GSTComplianceController {
    private final GSTComplianceService service;
    public GSTComplianceController(GSTComplianceService service){this.service=service;}
    @GetMapping("/gateway") public Object gateway(){return service.gateway();}
    @GetMapping("/preparation") public Object preparation(@RequestParam String period,@RequestParam(required=false) Long registrationId){return service.preparation(period,registrationId);}
    @GetMapping("/statements") public Object statements(@RequestParam String period,@RequestParam(required=false) Long registrationId){return service.statementLines(period,registrationId);}
    @PostMapping("/statements") public Object importStatement(@RequestParam String period,@RequestParam(required=false) Long registrationId,@RequestBody List<GSTStatementLine> rows){return service.importStatement(period,registrationId,rows);}
    @PutMapping("/itc/{invoiceId}") public Object review(@PathVariable Long invoiceId,@RequestBody GSTComplianceService.Review review){return service.review(invoiceId,review);}
    @PostMapping("/payments") public Object payment(@RequestParam String period,@RequestParam(required=false) Long registrationId,@RequestBody GSTPayment payment){return service.payment(period,registrationId,payment);}
    @PostMapping("/periods") public Object period(@RequestParam String period){return service.createPeriod(period);}
    @GetMapping("/annual") public Object annual(@RequestParam int startYear,@RequestParam(required=false) Long registrationId){return service.annualReconciliation(startYear,registrationId);}
    @GetMapping("/declared-returns") public Object declared(@RequestParam String period,@RequestParam(required=false) Long registrationId){return service.declaredReturns(period,registrationId);}
    @PostMapping("/declared-returns") public Object imported(@RequestParam String period,@RequestParam(required=false) Long registrationId,@RequestBody GSTReturn input){return service.importDeclaredReturn(period,registrationId,input);}
    @GetMapping("/filings") public Object filings(){return service.filingList();}
    @PostMapping("/filings") public Object filing(@RequestParam String period,@RequestParam(required=false) Long registrationId,@RequestBody GSTComplianceService.FilingInput input){return service.recordFiling(period,registrationId,input);}
}
