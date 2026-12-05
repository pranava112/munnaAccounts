package com.vpm.Accounts.Controller.Accounts;

import java.util.Map;
import org.springframework.web.bind.annotation.*;
import com.vpm.Accounts.Service.InvoiceDocumentService;

@RestController
@RequestMapping("/api/invoice-documents")
public class InvoiceDocumentController {
    private final InvoiceDocumentService documents;
    public InvoiceDocumentController(InvoiceDocumentService documents) { this.documents = documents; }
    @GetMapping("/{billType}/{id}")
    public Map<String, Object> get(@PathVariable String billType, @PathVariable Long id) {
        return documents.document(billType, id);
    }
}
