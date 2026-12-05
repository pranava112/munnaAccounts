package com.vpm.Accounts.Controller.GST;
import com.vpm.Accounts.Service.GST.GSTRegisterService;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
@RestController
@RequestMapping("/api/tax/reports/gstr2-register")
public class Gstr2RegisterController {
    private final GSTRegisterService service;
    public Gstr2RegisterController(GSTRegisterService service){this.service=service;}
    @GetMapping public GSTRegisterService.Report get(@RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam(required=false) Long registrationId){return service.get(from,to,registrationId,"PURCHASE");}
}
