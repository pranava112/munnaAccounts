package com.vpm.Accounts.Controller.GST;
import com.vpm.Accounts.Service.GST.GSTComplianceService;
import org.springframework.web.bind.annotation.*;
import java.time.*;
@RestController
@RequestMapping("/api/tax/reports")
public class Gstr3BWorkingController {
    private final GSTComplianceService service;
    public Gstr3BWorkingController(GSTComplianceService service){this.service=service;}
    @GetMapping("/gstr3b-working") public Object get(@RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam(required=false) Long registrationId){
        if(from.isAfter(to) || !YearMonth.from(from).equals(YearMonth.from(to)))throw new IllegalArgumentException("Select dates within one month");
        if(!from.equals(YearMonth.from(from).atDay(1)) || !to.equals(YearMonth.from(to).atEndOfMonth()))throw new IllegalArgumentException("GSTR-3B preparation requires the full calendar month");
        return service.preparation(YearMonth.from(from).toString(),registrationId);
    }
}
