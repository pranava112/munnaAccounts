package com.vpm.Accounts.Controller.GST;
import org.springframework.web.bind.annotation.*;
import com.vpm.Accounts.Service.GST.TaxRateService;
import com.vpm.Accounts.Entity.GST.TaxRate;
@RestController @RequestMapping("/api/tax/rates")
public class TaxRateController {
    private final TaxRateService service;
    public TaxRateController(TaxRateService service){this.service=service;}
    @GetMapping public Object list(){return service.list();}
    @PostMapping public Object create(@RequestBody TaxRate input){return service.create(input);}
}
