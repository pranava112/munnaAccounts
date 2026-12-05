package com.vpm.Accounts.Service.GST;

import com.vpm.Accounts.DTO.GST.GSTR1SummaryDTO;
import com.vpm.Accounts.DTO.GST.GSTR3BSummaryDTO;
import com.vpm.Accounts.DTO.GST.GSTCalculationRequest;
import com.vpm.Accounts.DTO.GST.GSTCalculationResponse;
import com.vpm.Accounts.DTO.GST.TaxCalculationRequest;
import com.vpm.Accounts.DTO.GST.TaxReconciliationDTO;
import com.vpm.Accounts.DTO.GST.TaxWithholdingReport;
import com.vpm.Accounts.Entity.CreditDebitNote;
import com.vpm.Accounts.Entity.GST.*;
import com.vpm.Accounts.Entity.JournalEntry;
import com.vpm.Accounts.Entity.JournalEntryLine;
import com.vpm.Accounts.Entity.FinancialYear;
import com.vpm.Accounts.Entity.AccountingPeriod;
import com.vpm.Accounts.Enum.InvoiceStatus;
import com.vpm.Accounts.Repository.GST.*;
import com.vpm.Accounts.Entity.Account;
import com.vpm.Accounts.Entity.Product;
import com.vpm.Accounts.Entity.Sale;
import com.vpm.Accounts.Entity.SaleItem;
import com.vpm.Accounts.Entity.Purchase;
import com.vpm.Accounts.Entity.PurchaseItem;
import com.vpm.Accounts.Repository.AccountRepository;
import com.vpm.Accounts.Repository.ProductRepository;
import com.vpm.Accounts.Repository.JournalEntryRepository;
import com.vpm.Accounts.Repository.FinancialYearRepository;
import com.vpm.Accounts.Repository.AccountingPeriodRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

@Service
public class TaxApiService {
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final Collection<InvoiceStatus> RETURNABLE_STATUSES = List.of(
            InvoiceStatus.CONFIRMED,
            InvoiceStatus.E_INVOICE_GENERATED,
            InvoiceStatus.E_WAY_BILL_GENERATED);

    private final GSTRegistrationRepository registrationRepository;
    private final TaxInvoiceRepository invoiceRepository;
    private final CreditDebitNoteRepository noteRepository;
    private final HsnSacCodeRepository hsnRepository;
    private final TaxPeriodRepository periodRepository;
    private final GSTReturnRepository returnRepository;
    private final TdsTransactionRepository transactionRepository;
    private final EInvoiceRecordRepository eInvoiceRepository;
    private final EWayBillRecordRepository eWayBillRepository;
    private final GSTCalculationService calculationService;
    private final GSTReturnService returnService;
    private final TDSService tdsService;
    private final ObjectProvider<EInvoiceProvider> eInvoiceProviders;
    private final ObjectProvider<EWayBillProvider> eWayBillProviders;

    @Autowired
    private TenantTaxSettingsRepository tenantTaxSettingsRepository;

    @Autowired
    private com.vpm.Accounts.Service.AuditService gstAudit;

    @Autowired
    private TaxRateService taxRateService;

    @Autowired
    private GSTComplianceService complianceService;

    @Autowired
    private GSTFilingRecordRepository filingRecordRepository;

    @Autowired
    private com.fasterxml.jackson.databind.ObjectMapper gstJson;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private JournalEntryRepository journalEntryRepository;

    @Autowired
    private FinancialYearRepository financialYearRepository;

    @Autowired
    private AccountingPeriodRepository accountingPeriodRepository;

    @Value("${gst.gateway.live-enabled:false}")
    private boolean liveGatewayEnabled;

    public TaxApiService(
            GSTRegistrationRepository registrationRepository,
            TaxInvoiceRepository invoiceRepository,
            CreditDebitNoteRepository noteRepository,
            HsnSacCodeRepository hsnRepository,
            TaxPeriodRepository periodRepository,
            GSTReturnRepository returnRepository,
            TdsTransactionRepository transactionRepository,
            EInvoiceRecordRepository eInvoiceRepository,
            EWayBillRecordRepository eWayBillRepository,
            GSTCalculationService calculationService,
            GSTReturnService returnService,
            TDSService tdsService,
            ObjectProvider<EInvoiceProvider> eInvoiceProviders,
            ObjectProvider<EWayBillProvider> eWayBillProviders) {
        this.registrationRepository = registrationRepository;
        this.invoiceRepository = invoiceRepository;
        this.noteRepository = noteRepository;
        this.hsnRepository = hsnRepository;
        this.periodRepository = periodRepository;
        this.returnRepository = returnRepository;
        this.transactionRepository = transactionRepository;
        this.eInvoiceRepository = eInvoiceRepository;
        this.eWayBillRepository = eWayBillRepository;
        this.calculationService = calculationService;
        this.returnService = returnService;
        this.tdsService = tdsService;
        this.eInvoiceProviders = eInvoiceProviders;
        this.eWayBillProviders = eWayBillProviders;
    }

    @Transactional(readOnly = true)
    public TenantTaxSettings taxSettings() {
        return tenantTaxSettingsRepository.findFirstByOrderByIdAsc()
                .orElseGet(TenantTaxSettings::new);
    }

    @Transactional
    public TenantTaxSettings updateTaxSettings(TenantTaxSettings input) {
        if (input == null) {
            throw badRequest("GST settings are required");
        }
        TenantTaxSettings settings = tenantTaxSettingsRepository.findFirstByOrderByIdAsc()
                .orElseGet(TenantTaxSettings::new);
        settings.setGstEnabled(input.isGstEnabled());
        settings.setTaxInclusive(input.isTaxInclusive());
        return tenantTaxSettingsRepository.save(settings);
    }

    @Transactional(readOnly = true)
    public GSTCalculationResponse calculateGst(GSTCalculationRequest request) {
        requireGstEnabled();
        if (request == null) {
            throw badRequest("GST calculation details are required");
        }
        List<GSTRegistration> registrations = registrationRepository.findAllByActiveTrue();
        if (registrations.size() != 1) {
            throw badRequest("GST calculation requires exactly one active company GST registration");
        }
        GSTRegistration registration = registrations.get(0);
        request.setSupplierStateCode(registration.getStateCode());
        request.setTaxInclusive(taxSettings().isTaxInclusive());
        return calculationService.calculate(request);
    }

    @Transactional
    public void syncSaleTax(Sale sale) {
        if (sale == null || sale.getId() == null) {
            throw badRequest("A saved sale is required for GST processing");
        }
        if (!taxSettings().isGstEnabled()) {
            if (invoiceRepository.findBySourceTypeAndSourceId("SALE", sale.getId()).isPresent()) {
                throw conflict("This sale already has GST history. Re-enable GST before changing it.");
            }
            resetSaleTax(sale);
            return;
        }
        Account customer = accountRepository.findFirstByNameIgnoreCase(sale.getCustomerName())
                .orElseThrow(() -> badRequest("GST is enabled: create the customer account with a state before posting this sale"));
        List<TaxInvoiceLine> lines = new ArrayList<>();
        for (SaleItem item : sale.getItems()) {
            lines.add(sourceLine(item.getProduct(), item.getQuantity(), item.getPrice(), sale.getDate()));
        }
        TaxInvoice invoice = saveSourceInvoice(
                "SALE", sale.getId(), sale.getVoucherNumber(), sale.getDate(),
                sale.getCustomerName(), customer.getGstin(), customer.getStateCode(),
                lines, sale.getSubtotal(), sale.getDiscountAmount(), sale.getGstRegistrationId());
        sale.setGstTaxableAmount(invoice.getTaxableAmount());
        sale.setGstCgst(invoice.getCgst());
        sale.setGstSgst(invoice.getSgst());
        sale.setGstIgst(invoice.getIgst());
        sale.setGstCess(invoice.getCess());
        sale.setGstTotal(invoice.getTotalTax());
        sale.setGrandTotal(invoice.getGrandTotal());
        BigDecimal due = invoice.getGrandTotal().subtract(safe(sale.getCommissionAmount())).max(BigDecimal.ZERO);
        BigDecimal cashPaid = sale.isPartialCashEnabled() ? safe(sale.getCashPaid()) : BigDecimal.ZERO;
        if (cashPaid.compareTo(due) > 0) {
            throw badRequest("Cash paid cannot exceed the GST-inclusive amount due");
        }
        sale.setCreditAmount(due.subtract(cashPaid));
    }

    @Transactional
    public void syncPurchaseTax(Purchase purchase) {
        if (purchase == null || purchase.getId() == null) {
            throw badRequest("A saved purchase is required for GST processing");
        }
        if (!taxSettings().isGstEnabled()) {
            if (invoiceRepository.findBySourceTypeAndSourceId("PURCHASE", purchase.getId()).isPresent()) {
                throw conflict("This purchase already has GST history. Re-enable GST before changing it.");
            }
            resetPurchaseTax(purchase);
            return;
        }
        Account supplier = accountRepository.findFirstByNameIgnoreCase(purchase.getSupplierName())
                .orElseThrow(() -> badRequest("GST is enabled: create the supplier account with a state before posting this purchase"));
        List<TaxInvoiceLine> lines = new ArrayList<>();
        for (PurchaseItem item : purchase.getItems()) {
            lines.add(sourceLine(item.getProduct(), item.getQuantity(), item.getPrice(), purchase.getDate()));
        }
        TaxInvoice invoice = saveSourceInvoice(
                "PURCHASE", purchase.getId(), purchase.getVoucherNumber(), purchase.getDate(),
                purchase.getSupplierName(), supplier.getGstin(), supplier.getStateCode(),
                lines, purchase.getItems().stream()
                        .map(PurchaseItem::getTotal).reduce(BigDecimal.ZERO, BigDecimal::add),
                BigDecimal.ZERO, purchase.getGstRegistrationId());
        invoice.setSupplierDocumentNumber(purchase.getSupplierInvoiceNumber());
        invoiceRepository.save(invoice);
        purchase.setGstTaxableAmount(invoice.getTaxableAmount());
        purchase.setGstCgst(invoice.getCgst());
        purchase.setGstSgst(invoice.getSgst());
        purchase.setGstIgst(invoice.getIgst());
        purchase.setGstCess(invoice.getCess());
        purchase.setGstTotal(invoice.getTotalTax());
        purchase.setGrandTotal(invoice.getGrandTotal());
    }

    private TaxInvoiceLine sourceLine(Product product, int quantity, BigDecimal rate, LocalDate date) {
        if (product == null) {
            throw badRequest("Every GST transaction line must reference a product");
        }
        String supplyType = product.getGstSupplyType() == null
                ? "TAXABLE" : product.getGstSupplyType().trim().toUpperCase();
        if (!java.util.Set.of("TAXABLE", "ZERO_RATED", "NIL_RATED", "EXEMPT", "NON_GST")
                .contains(supplyType)) {
            throw badRequest("Invalid GST supply classification for product " + product.getName());
        }
        TaxInvoiceLine line = new TaxInvoiceLine();
        line.setDescription(product.getName());
        line.setHsnSacCode(product.getHsnSacCode());
        line.setGstUqc(product.getGstUqc());
        line.setProductId(product.getId());
        line.setQuantity(BigDecimal.valueOf(quantity));
        line.setRate(rate);
        line.setGstSupplyType(supplyType);
        if ("ZERO_RATED".equals(supplyType)) {
            line.setGstRate(BigDecimal.ZERO);
            line.setCessRate(BigDecimal.ZERO);
        } else {
            line.setGstRate(safe(product.getGstRate()));
            line.setCessRate(safe(product.getCessRate()));
            if ("TAXABLE".equals(supplyType) && taxRateService != null && date != null) {
                taxRateService.effective(product.getHsnSacCode(), date).ifPresent(taxRate -> {
                    line.setGstRate(taxRate.getRate());
                    line.setCessRate(taxRate.getCessRate());
                });
            }
        }
        return line;
    }

    private TaxInvoice saveSourceInvoice(
            String sourceType, Long sourceId, String invoiceNumber, LocalDate date,
            String partyName, String partyGstin, String partyStateCode,
            List<TaxInvoiceLine> lines, BigDecimal subtotal, BigDecimal discount, Long registrationId) {
        if (date == null || invoiceNumber == null || invoiceNumber.isBlank()) {
            throw badRequest("GST transaction date and voucher number are required");
        }
        requireGstEnabled();
        TenantTaxSettings settings = tenantTaxSettingsRepository.findFirstByOrderByIdAsc()
                .orElseThrow(() -> badRequest("GST settings must be saved before posting a GST transaction"));
        List<GSTRegistration> registrations = registrationRepository.findAllByActiveTrue();
        GSTRegistration company;
        if (registrationId == null) {
            if(registrations.size()!=1) throw badRequest("Select the company GST registration for this voucher");
            company=registrations.get(0);
        } else company=registrations.stream().filter(r->registrationId.equals(r.getId())).findFirst()
                .orElseThrow(()->badRequest("Selected company GST registration is inactive or unavailable"));
        String companyState = requiredSupplierStateCode(company);
        if (partyStateCode == null || !partyStateCode.trim().matches("\\d{2}")) {
            throw badRequest("GST-enabled posting requires a two-digit state code on the customer or supplier account");
        }
        String normalizedPartyGstin = normalizeOptionalGstin(partyGstin);
        if (normalizedPartyGstin != null
                && !normalizedPartyGstin.substring(0, 2).equals(partyStateCode.trim())) {
            throw badRequest("Customer or supplier GSTIN state code must match the account state");
        }
        validatePeriodOpen(date);
        boolean purchase = "PURCHASE".equals(sourceType);
        String supplierState = purchase ? partyStateCode.trim() : companyState;
        String customerState = purchase ? companyState : partyStateCode.trim();
        TaxInvoice invoice = invoiceRepository.findBySourceTypeAndSourceId(sourceType, sourceId)
                .orElseGet(TaxInvoice::new);
        if (invoice.getId() != null) {
            validatePeriodOpen(invoice.getInvoiceDate());
            if (hasLiveEInvoice(invoice.getId()) || hasLiveEWayBill(invoice.getId())) {
                throw conflict("Cancel the active gateway documents before changing the source voucher");
            }
        }
        if (invoice.getId() != null && invoice.getStatus() == InvoiceStatus.CANCELLED) {
            throw conflict("A cancelled GST invoice cannot be reactivated by editing its source voucher");
        }
        if (invoice.getId() != null && hasActiveNotes(invoice.getId())) {
            throw conflict("A GST invoice with credit/debit notes cannot be changed; create an adjustment note instead");
        }
        if (invoice.getId() == null) {
            invoice.setInvoiceNumber(invoiceNumber);
        }
        if(invoice.getId()!=null) {
            String oldCompany=purchase?invoice.getCustomerGSTIN():invoice.getSupplierGSTIN();
            if(!company.getGstin().equalsIgnoreCase(oldCompany))throw conflict("A posted voucher cannot change company GSTIN; cancel it and create a new voucher");
        }
        invoice.setInvoiceDate(date);
        invoice.setCustomerName(partyName);
        invoice.setTransactionType(purchase ? "PURCHASE" : "SALES");
        invoice.setSourceType(sourceType);
        invoice.setSourceId(sourceId);
        invoice.setSupplierGSTIN(purchase ? normalizedPartyGstin : company.getGstin());
        invoice.setCustomerGSTIN(purchase ? company.getGstin() : normalizedPartyGstin);
        invoice.setCustomerStateCode(customerState);
        invoice.setSupplierStateCode(supplierState);
        invoice.setPlaceOfSupply(customerState);

        calculateSourceInvoice(invoice,lines,subtotal,discount,settings.isTaxInclusive(),supplierState,customerState);
        invoice.setStatus(InvoiceStatus.CONFIRMED);
        captureIdentity(invoice, company);
        return invoiceRepository.save(invoice);
    }

    private void calculateSourceInvoice(TaxInvoice invoice,List<TaxInvoiceLine> lines,BigDecimal subtotal,
            BigDecimal discount,boolean inclusive,String supplierState,String customerState) {
        if(lines==null || lines.isEmpty() || safe(discount).signum()<0 || safe(discount).compareTo(safe(subtotal))>0)
            throw badRequest("Invoice needs lines and discount between zero and subtotal");
        BigDecimal totalBeforeDiscount = safe(subtotal);
        BigDecimal discountFactor = totalBeforeDiscount.signum() > 0
                ? totalBeforeDiscount.subtract(safe(discount)).max(BigDecimal.ZERO)
                        .divide(totalBeforeDiscount, 10, RoundingMode.HALF_UP)
                : BigDecimal.ONE;
        BigDecimal taxable = BigDecimal.ZERO;
        BigDecimal cgst = BigDecimal.ZERO;
        BigDecimal sgst = BigDecimal.ZERO;
        BigDecimal igst = BigDecimal.ZERO;
        BigDecimal cess = BigDecimal.ZERO;
        List<TaxInvoiceLine> calculatedLines = new ArrayList<>();
        BigDecimal allocated = BigDecimal.ZERO;
        BigDecimal originalCumulative = BigDecimal.ZERO;
        BigDecimal discountedTotal = totalBeforeDiscount.subtract(safe(discount)).setScale(2,RoundingMode.HALF_UP);
        int sourceIndex=0;
        for (TaxInvoiceLine source : lines) {
            if (source.getQuantity() == null || source.getQuantity().signum() <= 0
                    || source.getRate() == null || source.getRate().signum() < 0) {
                throw badRequest("GST product line quantity and price are invalid");
            }
            String supplyType = source.getGstSupplyType() == null
                    ? "TAXABLE" : source.getGstSupplyType().trim().toUpperCase();
            String hsnSacCode = source.getHsnSacCode() == null
                    ? "" : source.getHsnSacCode().trim();
            boolean validHsnSacCode = hsnSacCode.matches("\\d{4,8}");
            if ("TAXABLE".equals(supplyType) && !validHsnSacCode) {
                throw badRequest("Taxable GST products must have a valid 4 to 8 digit HSN/SAC code");
            }
            if (!hsnSacCode.isEmpty() && !validHsnSacCode) {
                throw badRequest("HSN/SAC code must contain 4 to 8 digits when provided");
            }
            source.setHsnSacCode(hsnSacCode.isEmpty() ? null : hsnSacCode);
            originalCumulative=originalCumulative.add(source.getRate().multiply(source.getQuantity()));
            BigDecimal lineAmount = originalCumulative.multiply(discountFactor)
                    .setScale(2,RoundingMode.HALF_UP).subtract(allocated);
            if (++sourceIndex == lines.size()) lineAmount = discountedTotal.subtract(allocated);
            allocated = allocated.add(lineAmount);
            GSTCalculationRequest request = new GSTCalculationRequest();
            request.setTaxableAmount(lineAmount);
            request.setGstRate(safe(source.getGstRate()));
            request.setCessRate(safe(source.getCessRate()));
            request.setTaxInclusive(inclusive);
            request.setSupplierStateCode(supplierState);
            request.setCustomerStateCode(customerState);
            var result = calculationService.calculate(request);
            // Keep the original unit price; taxableAmount preserves allocated discount.
            if(java.util.Set.of("NIL_RATED","EXEMPT","NON_GST").contains(source.getGstSupplyType()) && result.getTotalTax().signum()!=0)
                throw badRequest("Exempt, nil-rated and non-GST products must have zero GST and cess rates");
            source.setInvoice(invoice);
            source.setTaxInclusive(inclusive);
            source.setTaxableAmount(result.getTaxableAmount());
            source.setCgst(result.getCgst());
            source.setSgst(result.getSgst());
            source.setIgst(result.getIgst());
            source.setCess(result.getCess());
            calculatedLines.add(source);
            taxable = taxable.add(result.getTaxableAmount());
            cgst = cgst.add(result.getCgst());
            sgst = sgst.add(result.getSgst());
            igst = igst.add(result.getIgst());
            cess = cess.add(result.getCess());
        }
        invoice.setLines(calculatedLines);
        invoice.setTaxableAmount(taxable);
        invoice.setCgst(cgst);
        invoice.setSgst(sgst);
        invoice.setIgst(igst);
        invoice.setCess(cess);
        invoice.setTotalTax(cgst.add(sgst).add(igst).add(cess));
        invoice.setGrandTotal(invoice.getTaxableAmount().add(invoice.getTotalTax()));
    }

    public record QuoteLine(Long productId,int quantity,BigDecimal price) {}
    public record QuoteRequest(String transactionType,Long registrationId,LocalDate date,String partyName,
            BigDecimal discountAmount,boolean discountEnabled,String discountType,BigDecimal discountValue,boolean preserveInvoicePrices,List<QuoteLine> items) {}
    @Transactional(readOnly=true)
    public TaxInvoice quote(QuoteRequest request) {
        requireGstEnabled();
        if(request==null || request.date()==null || request.partyName()==null || request.items()==null
                || !java.util.Set.of("SALES","PURCHASE").contains(request.transactionType()))throw badRequest("Select a party, date and transaction items");
        var active=registrationRepository.findAllByActiveTrue();
        var company=request.registrationId()==null?(active.size()==1?active.get(0):null):active.stream().filter(r->request.registrationId().equals(r.getId())).findFirst().orElse(null);
        if(company==null)throw badRequest("Select an active company GST registration");
        var party=accountRepository.findFirstByNameIgnoreCase(request.partyName()).orElseThrow(()->badRequest("Select an existing party account"));
        if(party.getStateCode()==null || !party.getStateCode().matches("\\d{2}"))throw badRequest("Party state code is required");
        boolean purchase="PURCHASE".equals(request.transactionType());
        String supplierState=purchase?party.getStateCode():company.getStateCode(),buyerState=purchase?company.getStateCode():party.getStateCode();
        List<TaxInvoiceLine> lines=new ArrayList<>();BigDecimal subtotal=BigDecimal.ZERO;
        for(var item:request.items()){
            var product=productRepository.findById(item.productId()).filter(v->com.vpm.Accounts.security.TenantContext.require().equals(v.getTenantId())).orElseThrow(()->badRequest("Product not found"));
            if(!product.isActive())throw badRequest("Product is inactive");
            BigDecimal rate=!purchase && !request.preserveInvoicePrices() && product.getSellingPrice()!=null?product.getSellingPrice():item.price();
            if(rate==null || item.quantity()<=0)throw badRequest("Select positive quantities and valid prices");
            var line=sourceLine(product,item.quantity(),rate,request.date());lines.add(line);subtotal=subtotal.add(rate.multiply(BigDecimal.valueOf(item.quantity())));
        }
        TaxInvoice preview=new TaxInvoice();
        calculateSourceInvoice(preview,lines,subtotal,purchase?BigDecimal.ZERO:GSTDiscount.calculate(request.discountEnabled(),request.discountType(),request.discountValue(),subtotal),taxSettings().isTaxInclusive(),supplierState,buyerState);
        return preview;
    }

    private void captureIdentity(TaxInvoice invoice, GSTRegistration company) {
        if (gstJson == null) return;
        try {
            if (invoice.getIssuerSnapshot() == null) invoice.setIssuerSnapshot(gstJson.writeValueAsString(company));
            if (invoice.getPartySnapshot() == null && accountRepository != null) {
                var account = accountRepository.findFirstByNameIgnoreCase(invoice.getCustomerName());
                if (account.isPresent()) invoice.setPartySnapshot(gstJson.writeValueAsString(account.get()));
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("Cannot preserve GST invoice identities", ex);
        }
    }

    private String normalizeOptionalGstin(String gstin) {
        if (gstin == null || gstin.isBlank()) return null;
        String normalized = gstin.trim().toUpperCase();
        if (!isValidGstin(normalized)) throw badRequest("Customer or supplier GSTIN is invalid");
        return normalized;
    }

    @Transactional
    public void cancelSourceInvoice(String sourceType, Long sourceId) {
        invoiceRepository.findBySourceTypeAndSourceId(sourceType, sourceId).ifPresent(invoice -> {
            validatePeriodOpen(invoice.getInvoiceDate());
            if (hasLiveEInvoice(invoice.getId()) || hasLiveEWayBill(invoice.getId())) {
                throw conflict("Cancel active gateway documents before deleting the source voucher");
            }
            if (hasActiveNotes(invoice.getId())) {
                throw conflict("GST invoice with adjustment notes cannot be removed");
            }
            invoice.setStatus(InvoiceStatus.CANCELLED);
            invoiceRepository.save(invoice);
        });
    }

    private void resetSaleTax(Sale sale) {
        sale.setGstTaxableAmount(BigDecimal.ZERO);
        sale.setGstCgst(BigDecimal.ZERO);
        sale.setGstSgst(BigDecimal.ZERO);
        sale.setGstIgst(BigDecimal.ZERO);
        sale.setGstCess(BigDecimal.ZERO);
        sale.setGstTotal(BigDecimal.ZERO);
        sale.setGrandTotal(safe(sale.getNetAmount()));
        sale.setCreditAmount(safe(sale.getNetAmount()).subtract(safe(sale.getCashPaid()))
                .subtract(safe(sale.getCommissionAmount())).max(BigDecimal.ZERO));
    }

    private void resetPurchaseTax(Purchase purchase) {
        purchase.setGstTaxableAmount(BigDecimal.ZERO);
        purchase.setGstCgst(BigDecimal.ZERO);
        purchase.setGstSgst(BigDecimal.ZERO);
        purchase.setGstIgst(BigDecimal.ZERO);
        purchase.setGstCess(BigDecimal.ZERO);
        purchase.setGstTotal(BigDecimal.ZERO);
        purchase.setGrandTotal(purchase.getItems() == null ? BigDecimal.ZERO
                : purchase.getItems().stream().map(PurchaseItem::getTotal)
                        .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    @Transactional(readOnly = true)
    public List<GSTRegistration> registrations() {
        return registrationRepository.findAll();
    }

    @Transactional
    public GSTRegistration createRegistration(GSTRegistration input) {
        validateRegistration(input);
        String gstin = input.getGstin().trim().toUpperCase();
        if (registrationRepository.existsByGstin(gstin)) {
            throw conflict("GSTIN is already registered");
        }
        GSTRegistration registration = new GSTRegistration();
        copyRegistration(input, registration);
        registration.setGstin(gstin);
        return registrationRepository.save(registration);
    }

    @Transactional
    public GSTRegistration updateRegistration(Long id, GSTRegistration input) {
        validateRegistration(input);
        GSTRegistration existing = registrationRepository.findById(id)
                .filter(v -> com.vpm.Accounts.security.TenantContext.get()==null || com.vpm.Accounts.security.TenantContext.require().equals(v.getTenantId()))
                .orElseThrow(() -> notFound("GST registration not found"));
        String gstin = input.getGstin().trim().toUpperCase();
        registrationRepository.findByGstin(gstin).ifPresent(found -> {
            if (!found.getId().equals(id)) {
                throw conflict("GSTIN is already registered");
            }
        });
        existing.setGstin(gstin);
        existing.setLegalName(input.getLegalName().trim());
        existing.setTradeName(input.getTradeName());
        existing.setState(input.getState());
        existing.setStateCode(input.getStateCode());
        existing.setAddress(input.getAddress());
        existing.setRegistrationDate(input.getRegistrationDate());
        existing.setActive(input.isActive());
        existing.setRegistrationType(input.getRegistrationType());
        existing.setEInvoiceEnabled(input.isEInvoiceEnabled());
        existing.setEWayBillEnabled(input.isEWayBillEnabled());
        return registrationRepository.save(existing);
    }

    @Transactional(readOnly = true)
    public List<HsnSacCode> hsnSacCodes() {
        return hsnRepository.findAllByActiveTrueOrderByCodeAsc();
    }

    @Transactional(readOnly = true)
    public HsnSacCode hsnSacCode(String code) {
        return hsnRepository.findByCodeAndActiveTrue(code.trim())
                .orElseThrow(() -> notFound("HSN/SAC code not found"));
    }

    @Transactional
    public HsnSacCode createHsnSacCode(HsnSacCode input) {
        if (input == null || input.getCode() == null || input.getCode().isBlank()
                || input.getType() == null) {
            throw badRequest("Code and HSN/SAC type are required");
        }
        String code = input.getCode().trim();
        if (!code.matches("\\d{4,8}")) {
            throw badRequest("HSN/SAC code must contain 4 to 8 digits");
        }
        if (hsnRepository.existsByCode(code)) {
            throw conflict("HSN/SAC code already exists");
        }
        input.setCode(code);
        input.setActive(true);
        return hsnRepository.save(input);
    }

    @Transactional(readOnly = true)
    public List<TaxInvoice> invoices() {
        requireGstEnabled();
        return invoiceRepository.findAllByOrderByInvoiceDateDesc();
    }

    @Transactional(readOnly = true)
    public TaxInvoice invoice(Long id) {
        requireGstEnabled();
        return findInvoice(id);
    }

    @Transactional
    public TaxInvoice createInvoice(TaxInvoice input) {
        requireGstEnabled();
        validateInvoiceInput(input);
        String number = input.getInvoiceNumber().trim();
        if (invoiceRepository.findByInvoiceNumber(number).isPresent()) {
            throw conflict("Invoice number already exists");
        }
        TaxInvoice invoice = new TaxInvoice();
        copyInvoice(input, invoice);
        invoice.setInvoiceNumber(number);
        invoice.setStatus(InvoiceStatus.DRAFT);
        registrationRepository.findByGstinAndActiveTrue("PURCHASE".equals(invoice.getTransactionType())?invoice.getCustomerGSTIN():invoice.getSupplierGSTIN()).ifPresent(r -> captureIdentity(invoice,r));
        return invoiceRepository.save(invoice);
    }

    @Transactional
    public TaxInvoice updateInvoice(Long id, TaxInvoice input) {
        requireGstEnabled();
        validateInvoiceInput(input);
        TaxInvoice existing = findInvoice(id);
        if (existing.getStatus() != InvoiceStatus.DRAFT) {
            throw conflict("Only draft invoices can be edited");
        }
        String number = input.getInvoiceNumber().trim();
        invoiceRepository.findByInvoiceNumber(number).ifPresent(found -> {
            if (!found.getId().equals(id)) {
                throw conflict("Invoice number already exists");
            }
        });
        copyInvoice(input, existing);
        existing.setInvoiceNumber(number);
        return invoiceRepository.save(existing);
    }

    @Transactional
    public TaxInvoice confirmInvoice(Long id) {
        requireGstEnabled();
        TaxInvoice invoice = findInvoice(id);
        if (invoice.getStatus() != InvoiceStatus.DRAFT) {
            throw conflict("Only draft invoices can be confirmed");
        }
        validatePeriodOpen(invoice.getInvoiceDate());
        if (invoice.getLines() == null || invoice.getLines().isEmpty()) {
            throw badRequest("Invoice must contain at least one line");
        }
        invoice.setStatus(InvoiceStatus.CONFIRMED);
        return invoiceRepository.save(invoice);
    }

    @Transactional
    public TaxInvoice cancelInvoice(Long id) {
        requireGstEnabled();
        TaxInvoice invoice = findInvoice(id);
        if (invoice.getStatus() == InvoiceStatus.CANCELLED) {
            throw conflict("Invoice is already cancelled");
        }
        validatePeriodOpen(invoice.getInvoiceDate());
        if (hasLiveEInvoice(id) || hasLiveEWayBill(id)) {
            throw conflict("Cancel the active e-invoice and e-way bill with the GST gateway before cancelling this invoice");
        }
        invoice.setStatus(InvoiceStatus.CANCELLED);
        return invoiceRepository.save(invoice);
    }

    @Transactional(readOnly = true)
    public List<CreditDebitNote> notes() {
        requireGstEnabled();
        return noteRepository.findAllWithLines();
    }

    @Transactional(readOnly = true)
    public CreditDebitNote note(Long id) {
        requireGstEnabled();
        return noteRepository.findById(id)
                .filter(v -> com.vpm.Accounts.security.TenantContext.get()==null || com.vpm.Accounts.security.TenantContext.require().equals(v.getTenantId()))
                .orElseThrow(() -> notFound("Credit/debit note not found"));
    }

    @Transactional
    public CreditDebitNote createNote(CreditDebitNote input) {
        requireGstEnabled();
        validateNoteInput(input, null);
        CreditDebitNote note = new CreditDebitNote();
        note.setNoteNumber(input.getNoteNumber().trim());
        note.setNoteDate(input.getNoteDate());
        note.setNoteType(input.getNoteType());
        note.setOriginalInvoiceId(input.getOriginalInvoiceId());
        note.setTransactionType(input.getTransactionType());
        note.setReason(input.getReason());
        note.setTaxableAmount(input.getTaxableAmount());
        note.setCgst(input.getCgst());
        note.setSgst(input.getSgst());
        note.setIgst(input.getIgst());
        note.setCess(input.getCess());
        note.setTotal(input.getTotal());
        List<CreditDebitNoteLine> noteLines = input.getLines().stream().map(source -> {
            CreditDebitNoteLine line = new CreditDebitNoteLine();
            line.setOriginalInvoiceLineId(source.getOriginalInvoiceLineId());
            line.setProductId(source.getProductId());
            line.setDescription(source.getDescription());
            line.setHsnSacCode(source.getHsnSacCode());
            line.setQuantity(source.getQuantity());
            line.setRate(source.getRate());
            line.setTaxableAmount(source.getTaxableAmount());
            line.setGstRate(source.getGstRate());
            line.setCessRate(source.getCessRate());
            line.setCgst(source.getCgst());
            line.setSgst(source.getSgst());
            line.setIgst(source.getIgst());
            line.setCess(source.getCess());
            return line;
        }).toList();
        note.setLines(noteLines);
        note.setStatus(InvoiceStatus.DRAFT);
        return noteRepository.save(note);
    }

    @Transactional
    public CreditDebitNote updateDraftNote(Long id, CreditDebitNote input) {
        requireGstEnabled();
        CreditDebitNote note = note(id);
        if (note.getStatus() != InvoiceStatus.DRAFT) {
            throw conflict("Only draft return notes can be edited");
        }
        if (input == null || !java.util.Objects.equals(
                note.getOriginalInvoiceId(), input.getOriginalInvoiceId())) {
            throw badRequest("A draft return must keep its original invoice");
        }
        if (note.getNoteType() != input.getNoteType()
                || !java.util.Objects.equals(
                        note.getTransactionType(), input.getTransactionType())) {
            throw badRequest("A draft return cannot change its transaction type");
        }

        validateNoteInput(input, id);
        note.setNoteNumber(input.getNoteNumber().trim());
        note.setNoteDate(input.getNoteDate());
        note.setReason(input.getReason());
        note.setTaxableAmount(input.getTaxableAmount());
        note.setCgst(input.getCgst());
        note.setSgst(input.getSgst());
        note.setIgst(input.getIgst());
        note.setCess(input.getCess());
        note.setTotal(input.getTotal());
        List<CreditDebitNoteLine> lines = input.getLines().stream().map(source -> {
            CreditDebitNoteLine line = new CreditDebitNoteLine();
            line.setOriginalInvoiceLineId(source.getOriginalInvoiceLineId());
            line.setProductId(source.getProductId());
            line.setDescription(source.getDescription());
            line.setHsnSacCode(source.getHsnSacCode());
            line.setQuantity(source.getQuantity());
            line.setRate(source.getRate());
            line.setTaxableAmount(source.getTaxableAmount());
            line.setGstRate(source.getGstRate());
            line.setCessRate(source.getCessRate());
            line.setCgst(source.getCgst());
            line.setSgst(source.getSgst());
            line.setIgst(source.getIgst());
            line.setCess(source.getCess());
            return line;
        }).toList();
        note.setLines(lines);
        return noteRepository.save(note);
    }

    @Transactional
    public CreditDebitNote confirmNote(Long id) {
        requireGstEnabled();
        CreditDebitNote note = note(id);
        if (note.getStatus() != InvoiceStatus.DRAFT) {
            throw conflict("Only draft notes can be confirmed");
        }
        validatePeriodOpen(note.getNoteDate());
        applyReturnEffects(note);
        note.setStatus(InvoiceStatus.CONFIRMED);
        return noteRepository.save(note);
    }

    @Transactional
    public CreditDebitNote cancelNote(Long id) {
        requireGstEnabled();
        CreditDebitNote note = note(id);
        if (note.getStatus() != InvoiceStatus.DRAFT) {
            throw conflict("Only draft notes can be cancelled");
        }
        note.setStatus(InvoiceStatus.CANCELLED);
        return noteRepository.save(note);
    }

    @Transactional(readOnly = true)
    public GSTR1SummaryDTO gstr1(LocalDate from, LocalDate to) {
        requireGstEnabled();
        validateRange(from, to);
        return returnService.generateGSTR1(from, to);
    }

    public GSTR1SummaryDTO gstr1(LocalDate from,LocalDate to,Long registrationId) {
        requireGstEnabled();validateRange(from,to);return returnService.generateGSTR1(from,to,registrationId);
    }

    @Transactional(readOnly = true)
    public GSTR3BSummaryDTO gstr3b(int year, int month) {
        requireGstEnabled();
        var report = complianceService.preparation(yearMonth(year,month).toString(),null);
        var tree = gstJson.valueToTree(report);
        var outward = tree.path("section31").path("outwardTaxable");
        var zeroRated = tree.path("section31").path("zeroRated");
        var input = tree.path("section4").path("netItc");
        var cash = tree.path("utilization").path("cashRequired");
        GSTR3BSummaryDTO summary = new GSTR3BSummaryDTO();
        summary.setYear(year); summary.setMonth(month);
        summary.setOutwardTaxable(outward.path("taxableValue").decimalValue().add(zeroRated.path("taxableValue").decimalValue()));
        summary.setCgst(outward.path("cgst").decimalValue().add(zeroRated.path("cgst").decimalValue()));
        summary.setSgst(outward.path("sgst").decimalValue().add(zeroRated.path("sgst").decimalValue()));
        summary.setIgst(outward.path("igst").decimalValue().add(zeroRated.path("igst").decimalValue()));
        summary.setCess(outward.path("cess").decimalValue().add(zeroRated.path("cess").decimalValue()));
        summary.setTotalTax(summary.getCgst().add(summary.getSgst()).add(summary.getIgst()).add(summary.getCess()));
        summary.setInputCgst(input.path("cgst").decimalValue());summary.setInputSgst(input.path("sgst").decimalValue());
        summary.setInputIgst(input.path("igst").decimalValue());summary.setInputCess(input.path("cess").decimalValue());
        summary.setTaxPayable(cash.path("igst").decimalValue().add(cash.path("cgst").decimalValue()).add(cash.path("sgst").decimalValue()).add(cash.path("cess").decimalValue()));
        BigDecimal paid=BigDecimal.ZERO;
        for(var payment:complianceService.paymentList(yearMonth(year,month).toString(),null))
            paid=paid.add(payment.getIgst()).add(payment.getCgst()).add(payment.getSgst()).add(payment.getCess());
        summary.setTaxPaid(paid);summary.setStatus("REVIEW_REQUIRED");return summary;
    }

    @Transactional(readOnly = true)
    public List<TaxInvoice> salesRegister(LocalDate from, LocalDate to) {
        requireGstEnabled();
        validateRange(from, to);
        return invoiceRepository.findByTransactionTypeAndInvoiceDateBetweenAndStatusIn(
                "SALES", from, to, RETURNABLE_STATUSES);
    }

    @Transactional
    public TdsTransaction calculateWithholding(String type, TaxCalculationRequest request) {
        TdsTransaction transaction = new TdsTransaction();
        applyWithholdingInput(type, request, transaction);
        return transactionRepository.save(transaction);
    }

    @Transactional
    public TdsTransaction updateWithholding(Long id, String type, TaxCalculationRequest request) {
        TdsTransaction transaction = transactionRepository.findById(id)
                .orElseThrow(() -> notFound("TDS/TCS transaction not found"));
        if (!transaction.getType().equalsIgnoreCase(type)) {
            throw badRequest("Transaction type cannot be changed");
        }
        applyWithholdingInput(type, request, transaction);
        return transactionRepository.save(transaction);
    }

    private void applyWithholdingInput(String type, TaxCalculationRequest request, TdsTransaction transaction) {
        String normalizedType = type == null ? "" : type.trim().toUpperCase(java.util.Locale.ROOT);
        if (!"TDS".equals(normalizedType) && !"TCS".equals(normalizedType)) {
            throw badRequest("Transaction type must be TDS or TCS");
        }
        if (request == null || request.getTransactionDate() == null) {
            throw badRequest("Transaction date is required");
        }
        if (request.getPartyName() == null || request.getPartyName().isBlank()) {
            throw badRequest("Party name is required");
        }
        if (request.getReference() == null || request.getReference().isBlank()) {
            throw badRequest("Invoice or transaction reference is required");
        }
        BigDecimal amount = request.getAmount();
        BigDecimal rate = request.getRate();
        if (amount == null || amount.signum() < 0) {
            throw badRequest("Amount must be zero or greater");
        }
        if (rate == null || rate.signum() < 0 || rate.compareTo(HUNDRED) > 0) {
            throw badRequest("Rate must be between 0 and 100");
        }
        rate = rate.setScale(4, RoundingMode.HALF_UP);
        String direction = request.getDirection() == null ? "" : request.getDirection().trim().toUpperCase(java.util.Locale.ROOT);
        if ("TDS".equals(normalizedType) && !java.util.Set.of("RECEIVABLE", "PAYABLE").contains(direction)) {
            throw badRequest("TDS direction must be RECEIVABLE or PAYABLE");
        }
        if ("TCS".equals(normalizedType) && !direction.isEmpty() && !"COLLECTED".equals(direction)) {
            throw badRequest("TCS direction must be COLLECTED");
        }
        String pan = normalizeTaxIdentifier(request.getPartyPan(), "[A-Z]{5}[0-9]{4}[A-Z]", "PAN");
        String tan = normalizeTaxIdentifier(request.getCollectorTan(), "[A-Z]{4}[0-9]{5}[A-Z]", "TAN");
        String section = request.getSection() == null ? null : request.getSection().trim().toUpperCase(java.util.Locale.ROOT);
        if (section != null && !section.isBlank() && !section.matches("[A-Z0-9()/.-]{1,10}")) {
            throw badRequest("Tax section contains invalid characters");
        }
        BigDecimal settled = request.getTaxDeposited() == null ? BigDecimal.ZERO : request.getTaxDeposited();
        if (settled.signum() < 0) throw badRequest("Tax paid or credited cannot be negative");
        if (request.getChallanBsrCode() != null && !request.getChallanBsrCode().isBlank()
                && !request.getChallanBsrCode().trim().matches("\\d{7}")) {
            throw badRequest("Challan BSR code must contain seven digits");
        }
        validatePeriodOpen(request.getTransactionDate());
        BigDecimal roundedAmount = amount.setScale(2, RoundingMode.HALF_UP);
        BigDecimal tax = tdsService.calculate(roundedAmount, rate);

        transaction.setType(normalizedType);
        transaction.setDirection("TCS".equals(normalizedType) ? "COLLECTED" : direction);
        transaction.setTransactionDate(request.getTransactionDate());
        transaction.setReference(request.getReference().trim());
        transaction.setPartyName(request.getPartyName().trim());
        transaction.setSection(section == null || section.isBlank() ? null : section);
        transaction.setPartyPan(pan);
        transaction.setCollectorTan(tan);
        transaction.setPartyCategory(trimToNull(request.getPartyCategory()));
        transaction.setTaxableAmount(roundedAmount);
        transaction.setRate(rate);
        transaction.setTaxAmount(tax);
        transaction.setTaxDeposited(settled.setScale(2, RoundingMode.HALF_UP));
        transaction.setChallanDate(request.getChallanDate());
        transaction.setChallanBsrCode(trimToNull(request.getChallanBsrCode()));
        transaction.setChallanSerialNumber(trimToNull(request.getChallanSerialNumber()));
        transaction.setCreditReference(trimToNull(request.getCreditReference()));
        transaction.setStatus(settled.compareTo(tax) >= 0 ? "SETTLED" : "OPEN");
    }

    private String normalizeTaxIdentifier(String value, String pattern, String label) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.trim().toUpperCase(java.util.Locale.ROOT);
        if (!normalized.matches(pattern)) throw badRequest("Invalid " + label + " format");
        return normalized;
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    @Transactional(readOnly = true)
    public List<TdsTransaction> withholdingTransactions(String type) {
        return transactionRepository.findByTypeOrderByTransactionDateDesc(type);
    }

    @Transactional(readOnly = true)
    public List<TdsTransaction> withholdingReport(String type, LocalDate from, LocalDate to) {
        validateRange(from, to);
        return transactionRepository.findByTypeAndTransactionDateBetweenOrderByTransactionDateDesc(
                type, from, to);
    }

    @Transactional(readOnly = true)
    public TaxWithholdingReport tdsWorkpaper(String direction, LocalDate from, LocalDate to) {
        if (!"RECEIVABLE".equals(direction) && !"PAYABLE".equals(direction)) {
            throw badRequest("TDS direction must be RECEIVABLE or PAYABLE");
        }
        List<TdsTransaction> all = withholdingReport("TDS", from, to);
        int unclassified = (int) all.stream()
                .filter(row -> row.getDirection() == null
                        || (!"RECEIVABLE".equalsIgnoreCase(row.getDirection())
                        && !"PAYABLE".equalsIgnoreCase(row.getDirection())))
                .count();
        List<TdsTransaction> selected = all.stream()
                .filter(row -> direction.equalsIgnoreCase(row.getDirection()))
                .toList();
        return tdsService.report(
                "TDS " + direction.toLowerCase(java.util.Locale.ROOT) + " workpaper",
                "TDS", direction, from, to, selected, unclassified);
    }

    @Transactional(readOnly = true)
    public TaxWithholdingReport form27EqWorkpaper(LocalDate from, LocalDate to) {
        validateRange(from, to);
        if (from.getDayOfMonth() != 1
                || !java.util.Set.of(1, 4, 7, 10).contains(from.getMonthValue())
                || !to.equals(from.plusMonths(2).withDayOfMonth(from.plusMonths(2).lengthOfMonth()))) {
            throw badRequest("Form 27EQ workpapers require one complete quarter: Apr-Jun, Jul-Sep, Oct-Dec or Jan-Mar.");
        }
        List<TdsTransaction> records = withholdingReport("TCS", from, to);
        return tdsService.report("Form 27EQ TCS quarterly workpaper", "TCS", "COLLECTED",
                from, to, records, 0);
    }

    @Transactional(readOnly = true)
    public List<TaxPeriod> periods() {
        requireGstEnabled();
        return periodRepository.findAllByOrderByStartDateDesc();
    }

    @Transactional
    public TaxPeriod setPeriodLocked(Long id, boolean locked) {
        requireGstEnabled();
        TaxPeriod period = periodRepository.findById(id)
                .filter(v -> com.vpm.Accounts.security.TenantContext.get()==null || com.vpm.Accounts.security.TenantContext.require().equals(v.getTenantId()))
                .orElseThrow(() -> notFound("Tax period not found"));
        if (!locked && filingRecordRepository.findAllByTenantId(com.vpm.Accounts.security.TenantContext.require()).stream()
                .anyMatch(f -> period.getStartDate() != null && f.getPeriod().equals(YearMonth.from(period.getStartDate()).toString()))) {
            throw conflict("A period with recorded filed returns cannot be unlocked");
        }
        if(gstAudit!=null)gstAudit.record(locked?"GST_PERIOD_LOCK":"GST_PERIOD_UNLOCK","TaxPeriod",id,String.valueOf(period.isLocked()),String.valueOf(locked));
        period.setLocked(locked);
        period.setLockedAt(locked ? LocalDate.now() : null);
        period.setLockedBy(locked
                ? SecurityContextHolder.getContext().getAuthentication().getName()
                : null);
        return periodRepository.save(period);
    }

    @Transactional(readOnly = true)
    public TaxReconciliationDTO reconciliation(Long periodId) {
        requireGstEnabled();
        return buildReconciliation(findPeriod(periodId));
    }

    @Transactional
    public TaxReconciliationDTO reconcile(Long periodId) {
        requireGstEnabled();
        TaxPeriod period = findPeriod(periodId);
        TaxReconciliationDTO result = buildReconciliation(period);
        boolean matched = result.getTaxableDifference().signum() == 0
                && result.getTaxDifference().signum() == 0;
        period.setReconciliationStatus(matched ? "RECONCILED" : "MISMATCH");
        periodRepository.save(period);
        result.setStatus(period.getReconciliationStatus());
        return result;
    }

    @Transactional
    public EInvoiceRecord generateEInvoice(Long invoiceId) {
        requireGstEnabled();
        TaxInvoice invoice = findInvoice(invoiceId);
        if (invoice.getStatus() != InvoiceStatus.CONFIRMED) {
            throw conflict("E-invoices can only be generated for confirmed invoices");
        }
        if(!"SALES".equals(invoice.getTransactionType()))throw badRequest("Only outward sales invoices can generate an e-invoice");
        validatePeriodOpen(invoice.getInvoiceDate());
        requireLiveGatewayEnabled();
        EInvoiceProvider provider = eInvoiceProviders.getIfAvailable();
        if (provider == null) {
            throw unavailable("No EInvoiceProvider is configured. Connect a GST gateway adapter before generating e-invoices.");
        }
        if (eInvoiceRepository.findByInvoiceId(invoiceId).map(EInvoiceRecord::getIrn)
                .filter(irn -> !irn.isBlank()).isPresent()) {
            throw conflict("An e-invoice already exists for this invoice");
        }
        var response = provider.generate(invoice);
        if (response == null || response.getIrn() == null || response.getIrn().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "GST gateway did not return a valid IRN");
        }
        requireGatewaySuccess(response.getStatus(), "e-invoice generation");
        EInvoiceRecord record = eInvoiceRepository.findByInvoiceId(invoiceId)
                .orElseGet(EInvoiceRecord::new);
        record.setInvoiceId(invoiceId);
        record.setIrn(response.getIrn());
        record.setAckNumber(response.getAckNo());
        record.setAckDate(response.getAckDate());record.setQrCode(response.getQrCode());record.setSignedInvoice(response.getSignedInvoice());
        record.setStatus("GENERATED");
        record.setErrorMessage(response.getMessage());
        invoice.setStatus(InvoiceStatus.E_INVOICE_GENERATED);
        invoiceRepository.save(invoice);
        return eInvoiceRepository.save(record);
    }

    @Transactional
    public EInvoiceRecord cancelEInvoice(Long invoiceId, String reason) {
        requireGstEnabled();
        if (reason == null || reason.isBlank()) {
            throw badRequest("Cancellation reason is required");
        }
        EInvoiceRecord record = eInvoiceRepository.findByInvoiceId(invoiceId)
                .orElseThrow(() -> notFound("E-invoice record not found"));
        if("CANCELLED".equalsIgnoreCase(record.getStatus()))throw conflict("E-invoice is already cancelled");
        TaxInvoice invoice = findInvoice(invoiceId);
        validatePeriodOpen(invoice.getInvoiceDate());
        if (hasLiveEWayBill(invoiceId)) {
            throw conflict("Cancel the active e-way bill before cancelling the e-invoice");
        }
        if (record.getIrn() == null || record.getIrn().isBlank()) {
            throw conflict("E-invoice record has no IRN to cancel");
        }
        requireLiveGatewayEnabled();
        EInvoiceProvider provider = eInvoiceProviders.getIfAvailable();
        if (provider == null) {
            throw unavailable("No EInvoiceProvider is configured. Connect a GST gateway adapter before cancelling e-invoices.");
        }
        var response = provider.cancel(record.getIrn(), reason.trim());
        if (response == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "GST gateway returned an empty e-invoice cancellation response");
        }
        requireGatewaySuccess(response.getStatus(), "e-invoice cancellation");
        record.setStatus("CANCELLED");
        record.setErrorMessage(response.getMessage());
        invoice.setStatus(InvoiceStatus.CONFIRMED);
        invoiceRepository.save(invoice);
        return eInvoiceRepository.save(record);
    }

    @Transactional(readOnly = true)
    public EInvoiceRecord eInvoice(Long invoiceId) {
        requireGstEnabled();
        return eInvoiceRepository.findByInvoiceId(invoiceId)
                .orElseThrow(() -> notFound("E-invoice record not found"));
    }

    @Transactional
    public EWayBillRecord generateEWayBill(Long invoiceId) {
        requireGstEnabled();
        TaxInvoice invoice = findInvoice(invoiceId);
        if (invoice.getStatus() != InvoiceStatus.CONFIRMED
                && invoice.getStatus() != InvoiceStatus.E_INVOICE_GENERATED) {
            throw conflict("E-way bills can only be generated for confirmed invoices");
        }
        validatePeriodOpen(invoice.getInvoiceDate());
        requireLiveGatewayEnabled();
        EWayBillProvider provider = eWayBillProviders.getIfAvailable();
        if (provider == null) {
            throw unavailable("No EWayBillProvider is configured. Connect a GST gateway adapter before generating e-way bills.");
        }
        if (eWayBillRepository.findByInvoiceId(invoiceId).map(EWayBillRecord::getEwbNumber)
                .filter(number -> !number.isBlank()).isPresent()) {
            throw conflict("An e-way bill already exists for this invoice");
        }
        var response = provider.generate(invoice);
        if (response == null || response.getEwayBillNo() == null || response.getEwayBillNo().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "GST gateway did not return a valid e-way bill number");
        }
        requireGatewaySuccess(response.getStatus(), "e-way bill generation");
        EWayBillRecord record = eWayBillRepository.findByInvoiceId(invoiceId)
                .orElseGet(EWayBillRecord::new);
        record.setInvoiceId(invoiceId);
        record.setEwbNumber(response.getEwayBillNo());
        record.setStatus("GENERATED");
        record.setErrorMessage(response.getMessage());
        invoice.setStatus(InvoiceStatus.E_WAY_BILL_GENERATED);
        invoiceRepository.save(invoice);
        return eWayBillRepository.save(record);
    }

    @Transactional
    public EWayBillRecord updateEWayBillVehicle(Long id, String vehicleNumber) {
        requireGstEnabled();
        if (vehicleNumber == null || vehicleNumber.isBlank()) {
            throw badRequest("Vehicle number is required");
        }
        EWayBillRecord record = findEWayBill(id);
        if("CANCELLED".equalsIgnoreCase(record.getStatus()))throw conflict("E-way bill is already cancelled");
        if (record.getEwbNumber() == null || record.getEwbNumber().isBlank()) {
            throw conflict("E-way bill record has no bill number to update");
        }
        TaxInvoice invoice = findInvoice(record.getInvoiceId());
        validatePeriodOpen(invoice.getInvoiceDate());
        requireLiveGatewayEnabled();
        EWayBillProvider provider = eWayBillProviders.getIfAvailable();
        if (provider == null) {
            throw unavailable("No EWayBillProvider is configured. Connect a GST gateway adapter before updating vehicles.");
        }
        var response = provider.updateVehicle(record.getEwbNumber(), vehicleNumber.trim());
        if (response == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "GST gateway returned an empty vehicle update response");
        }
        requireGatewaySuccess(response.getStatus(), "vehicle update");
        record.setVehicleNumber(vehicleNumber.trim());
        record.setStatus("UPDATED");
        record.setErrorMessage(response.getMessage());
        return eWayBillRepository.save(record);
    }

    @Transactional
    public EWayBillRecord cancelEWayBill(Long id, String reason) {
        requireGstEnabled();
        if (reason == null || reason.isBlank()) {
            throw badRequest("Cancellation reason is required");
        }
        EWayBillRecord record = findEWayBill(id);
        if("CANCELLED".equalsIgnoreCase(record.getStatus()))throw conflict("E-way bill is already cancelled");
        if (record.getEwbNumber() == null || record.getEwbNumber().isBlank()) {
            throw conflict("E-way bill record has no bill number to cancel");
        }
        TaxInvoice invoice = findInvoice(record.getInvoiceId());
        validatePeriodOpen(invoice.getInvoiceDate());
        requireLiveGatewayEnabled();
        EWayBillProvider provider = eWayBillProviders.getIfAvailable();
        if (provider == null) {
            throw unavailable("No EWayBillProvider is configured. Connect a GST gateway adapter before cancelling e-way bills.");
        }
        var response = provider.cancel(record.getEwbNumber(), reason.trim());
        if (response == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "GST gateway returned an empty e-way bill cancellation response");
        }
        requireGatewaySuccess(response.getStatus(), "e-way bill cancellation");
        record.setStatus("CANCELLED");
        record.setErrorMessage(response.getMessage());
        if (hasLiveEInvoice(record.getInvoiceId())) {
            invoice.setStatus(InvoiceStatus.E_INVOICE_GENERATED);
        } else {
            invoice.setStatus(InvoiceStatus.CONFIRMED);
        }
        invoiceRepository.save(invoice);
        return eWayBillRepository.save(record);
    }

    @Transactional(readOnly = true)
    public EWayBillRecord eWayBill(Long id) {
        requireGstEnabled();
        return findEWayBill(id);
    }

    private TaxInvoice findInvoice(Long id) {
        return invoiceRepository.findById(id)
                .filter(v -> com.vpm.Accounts.security.TenantContext.get()==null || com.vpm.Accounts.security.TenantContext.require().equals(v.getTenantId()))
                .orElseThrow(() -> notFound("Tax invoice not found"));
    }

    private EWayBillRecord findEWayBill(Long id) {
        return eWayBillRepository.findById(id)
                .filter(v -> com.vpm.Accounts.security.TenantContext.get()==null || com.vpm.Accounts.security.TenantContext.require().equals(v.getTenantId()))
                .orElseThrow(() -> notFound("E-way bill record not found"));
    }

    private void requireLiveGatewayEnabled() {
        if (!liveGatewayEnabled) {
            throw unavailable("Live GST gateway calls are disabled. Select and configure an authorized provider before enabling them.");
        }
    }

    private boolean hasLiveEInvoice(Long invoiceId) {
        return eInvoiceRepository.findByInvoiceId(invoiceId)
                .filter(record -> record.getIrn() != null && !record.getIrn().isBlank())
                .filter(record -> !"CANCELLED".equalsIgnoreCase(record.getStatus()))
                .isPresent();
    }

    private boolean hasLiveEWayBill(Long invoiceId) {
        return eWayBillRepository.findByInvoiceId(invoiceId)
                .filter(record -> record.getEwbNumber() != null && !record.getEwbNumber().isBlank())
                .filter(record -> !"CANCELLED".equalsIgnoreCase(record.getStatus()))
                .isPresent();
    }

    private TaxPeriod findPeriod(Long id) {
        return periodRepository.findById(id)
                .filter(v -> com.vpm.Accounts.security.TenantContext.get()==null || com.vpm.Accounts.security.TenantContext.require().equals(v.getTenantId()))
                .orElseThrow(() -> notFound("Tax period not found"));
    }

    private void validateRegistration(GSTRegistration registration) {
        if (registration == null || !isValidGstin(registration.getGstin())
                || registration.getLegalName() == null || registration.getLegalName().isBlank()
                || registration.getRegistrationType() == null
                || registration.getStateCode() == null
                || !registration.getStateCode().matches("\\d{2}")
                || !registration.getGstin().trim().substring(0, 2)
                .equals(registration.getStateCode())) {
            throw badRequest("A valid GSTIN, matching two-digit state code, legal name, and registration type are required");
        }
    }

    private boolean isValidGstin(String gstin) {
        return gstin != null
                && gstin.trim().toUpperCase().matches("\\d{2}[A-Z]{5}\\d{4}[A-Z][1-9A-Z]Z[0-9A-Z]");
    }

    private void copyRegistration(GSTRegistration input, GSTRegistration target) {
        target.setLegalName(input.getLegalName().trim());
        target.setTradeName(input.getTradeName());
        target.setState(input.getState());
        target.setStateCode(input.getStateCode());
        target.setAddress(input.getAddress());
        target.setRegistrationDate(input.getRegistrationDate());
        target.setActive(input.isActive());
        target.setRegistrationType(input.getRegistrationType());
        target.setEInvoiceEnabled(input.isEInvoiceEnabled());
        target.setEWayBillEnabled(input.isEWayBillEnabled());
    }

    private void validateInvoiceInput(TaxInvoice invoice) {
        if (invoice == null || invoice.getInvoiceNumber() == null || invoice.getInvoiceNumber().isBlank()
                || invoice.getInvoiceDate() == null || invoice.getLines() == null || invoice.getLines().isEmpty()) {
            throw badRequest("Invoice number, date, and at least one invoice line are required");
        }
        if (!java.util.Set.of("SALES","PURCHASE").contains(invoice.getTransactionType() == null ? "SALES" : invoice.getTransactionType().trim().toUpperCase())) {
            throw badRequest("Transaction type must be SALES or PURCHASE");
        }
        if (invoice.getCustomerGSTIN() != null && !invoice.getCustomerGSTIN().isBlank()
                && !isValidGstin(invoice.getCustomerGSTIN())) {
            throw badRequest("Customer GSTIN is invalid");
        }
        validatePeriodOpen(invoice.getInvoiceDate());
    }

    private void copyInvoice(TaxInvoice input, TaxInvoice target) {
        target.setInvoiceDate(input.getInvoiceDate());
        target.setCustomerName(input.getCustomerName());
        target.setSupplierGSTIN(input.getSupplierGSTIN());
        target.setCustomerGSTIN(input.getCustomerGSTIN());
        target.setCustomerStateCode(input.getCustomerStateCode());
        target.setPlaceOfSupply(input.getPlaceOfSupply());
        target.setReverseCharge(input.isReverseCharge());
        String supply = input.getSupplyType() == null ? "TAXABLE" : input.getSupplyType().trim().toUpperCase();
        if (!java.util.Set.of("TAXABLE", "ZERO_RATED", "NIL_RATED", "EXEMPT", "NON_GST").contains(supply)) {
            throw badRequest("Invalid supply classification");
        }
        target.setSupplyType(supply);
        target.setTransactionType(input.getTransactionType() == null
                ? "SALES" : input.getTransactionType().trim().toUpperCase());
        List<TaxInvoiceLine> lines = new ArrayList<>();
        BigDecimal taxable = BigDecimal.ZERO;
        BigDecimal cgst = BigDecimal.ZERO;
        BigDecimal sgst = BigDecimal.ZERO;
        BigDecimal igst = BigDecimal.ZERO;
        BigDecimal cess = BigDecimal.ZERO;
        boolean purchase="PURCHASE".equals(target.getTransactionType());
        String companyGstin=purchase?input.getCustomerGSTIN():input.getSupplierGSTIN();
        GSTRegistration company;
        if(companyGstin==null || companyGstin.isBlank()){
            var active=registrationRepository.findAllByActiveTrue();
            if(active.size()!=1)throw badRequest("Select the company GSTIN for the invoice");
            company=active.get(0);
        }else company=registrationRepository.findByGstinAndActiveTrue(companyGstin.trim().toUpperCase())
                .orElseThrow(()->badRequest("Company GSTIN is not an active registration"));
        String supplierState;
        String buyerState;
        if(purchase){
            target.setCustomerGSTIN(company.getGstin());buyerState=company.getStateCode();
            String vendor=normalizeOptionalGstin(input.getSupplierGSTIN());target.setSupplierGSTIN(vendor);
            supplierState=vendor!=null?vendor.substring(0,2):input.getSupplierStateCode();
            if(supplierState==null || !supplierState.matches("\\d{2}"))throw badRequest("Unregistered supplier state is required");
            target.setCustomerStateCode(buyerState);
        }else{
            target.setSupplierGSTIN(company.getGstin());supplierState=requiredSupplierStateCode(company);buyerState=requiredCustomerStateCode(input);
        }
        target.setSupplierStateCode(supplierState);
        String pos=input.getPlaceOfSupply()==null || input.getPlaceOfSupply().isBlank()?buyerState:input.getPlaceOfSupply().trim();
        if(!pos.matches("\\d{2}"))throw badRequest("Place of supply must be a two-digit code");
        target.setPlaceOfSupply(pos);
        for (TaxInvoiceLine source : input.getLines()) {
            if (source == null || source.getQuantity() == null || source.getQuantity().signum() <= 0
                    || source.getRate() == null || source.getRate().signum() < 0
                    || source.getGstRate() == null || source.getGstRate().signum() < 0
                    || source.getGstRate().compareTo(HUNDRED) > 0
                    || isNegative(source.getCess())) {
                throw badRequest("Invoice lines require positive quantity, non-negative price, and GST rate from 0 to 100");
            }
            GSTCalculationRequest request = new GSTCalculationRequest();
            request.setTaxableAmount(source.getRate().multiply(source.getQuantity()));
            request.setGstRate(source.getGstRate());
            request.setCessRate(safe(source.getCessRate()));
            request.setTaxInclusive(source.isTaxInclusive());
            request.setSupplierStateCode(supplierState);
            request.setCustomerStateCode(pos);
            var calculated = calculationService.calculate(request);

            TaxInvoiceLine line = new TaxInvoiceLine();
            line.setInvoice(target);
            line.setDescription(source.getDescription());
            if(source.getHsnSacCode()==null || !source.getHsnSacCode().trim().matches("\\d{4,8}"))throw badRequest("Invoice lines require a 4 to 8 digit HSN/SAC code");
            line.setHsnSacCode(source.getHsnSacCode().trim());
            line.setGstUqc(GSTUnitOfQuantity.normalize(source.getGstUqc()));
            line.setGstSupplyType(target.getSupplyType());
            line.setQuantity(source.getQuantity());
            line.setRate(source.getRate());
            line.setTaxInclusive(source.isTaxInclusive());
            line.setGstRate(source.getGstRate());
            line.setTaxableAmount(calculated.getTaxableAmount());
            line.setCgst(calculated.getCgst());
            line.setSgst(calculated.getSgst());
            line.setIgst(calculated.getIgst());
            line.setCessRate(safe(source.getCessRate()));
            line.setCess(calculated.getCess());
            lines.add(line);
            taxable = taxable.add(calculated.getTaxableAmount());
            cgst = cgst.add(calculated.getCgst());
            sgst = sgst.add(calculated.getSgst());
            igst = igst.add(calculated.getIgst());
            cess = cess.add(calculated.getCess());
        }
        target.setLines(lines);
        target.setTaxableAmount(taxable);
        target.setCgst(cgst);
        target.setSgst(sgst);
        target.setIgst(igst);
        target.setCess(cess);
        BigDecimal totalTax = cgst.add(sgst).add(igst).add(cess);
        target.setTotalTax(totalTax);
        if (java.util.Set.of("NIL_RATED", "EXEMPT", "NON_GST").contains(target.getSupplyType())
                && totalTax.signum() != 0) {
            throw badRequest("Nil-rated, exempt and non-GST supplies cannot carry GST");
        }
        target.setGrandTotal(taxable.add(totalTax));
    }

    private String requiredSupplierStateCode(GSTRegistration registration) {
        if (registration.getStateCode() == null || registration.getStateCode().isBlank()) {
            throw badRequest("Active GST registration must have a supplier state code");
        }
        return registration.getStateCode().trim();
    }

    private String requiredCustomerStateCode(TaxInvoice invoice) {
        if (invoice.getCustomerStateCode() == null
                || !invoice.getCustomerStateCode().trim().matches("\\d{2}")) {
            throw badRequest("Customer state code is required");
        }
        return invoice.getCustomerStateCode().trim();
    }

    private void validateNoteInput(CreditDebitNote note, Long excludedNoteId) {
        if (note == null || note.getNoteNumber() == null || note.getNoteNumber().isBlank()
                || note.getNoteDate() == null || note.getNoteType() == null) {
            throw badRequest("Note number, date, and note type are required");
        }
        if (noteRepository.findByNoteNumber(note.getNoteNumber().trim())
                .filter(existing -> !java.util.Objects.equals(existing.getId(), excludedNoteId))
                .isPresent()) {
            throw conflict("Credit/debit note number already exists");
        }
        if (note.getOriginalInvoiceId() == null) {
            throw badRequest("Original invoice ID is required for a credit/debit note");
        }
        if (com.vpm.Accounts.security.TenantContext.get() != null) {
            invoiceRepository.lockForReturn(note.getOriginalInvoiceId(),com.vpm.Accounts.security.TenantContext.require())
                    .orElseThrow(()->notFound("Original GST invoice not found"));
        }
        TaxInvoice original = findInvoice(note.getOriginalInvoiceId());
        if (!RETURNABLE_STATUSES.contains(original.getStatus())) {
            throw conflict("Notes can only reference a confirmed, active invoice");
        }
        if (original.getSourceType() == null || original.getSourceId() == null
                || original.getLines() == null || original.getLines().isEmpty()) {
            throw conflict("Returns require a GST invoice linked to a sale or purchase voucher");
        }
        String direction = original.getTransactionType() == null
                ? "SALES" : original.getTransactionType().trim().toUpperCase();
        String noteDirection = note.getTransactionType() == null
                ? direction : note.getTransactionType().trim().toUpperCase();
        if (!direction.equals(noteDirection)) {
            throw badRequest("Credit/debit note direction must match the original invoice");
        }
        boolean salesCredit = "SALES".equals(direction)
                && (note.getNoteType() == com.vpm.Accounts.Enum.NoteType.CREDIT
                || note.getNoteType() == com.vpm.Accounts.Enum.NoteType.CREDIT_NOTE);
        boolean purchaseDebit = "PURCHASE".equals(direction)
                && (note.getNoteType() == com.vpm.Accounts.Enum.NoteType.DEBIT
                || note.getNoteType() == com.vpm.Accounts.Enum.NoteType.DEBIT_NOTE);
        if (!salesCredit && !purchaseDebit) {
            throw badRequest("Sales returns require a credit note; purchase returns require a debit note");
        }
        note.setTransactionType(direction);
        if (!("SALE".equals(original.getSourceType()) || "PURCHASE".equals(original.getSourceType()))) {
            throw badRequest("Returns must reference a sale or purchase GST invoice");
        }
        validatePeriodOpen(note.getNoteDate());
        if (note.getLines() == null || note.getLines().isEmpty()) {
            throw badRequest("Return quantities for at least one original invoice line are required");
        }

        Map<Long, TaxInvoiceLine> originalLines = new java.util.HashMap<>();
        for (TaxInvoiceLine line : original.getLines()) {
            if (line.getId() != null) {
                originalLines.put(line.getId(), line);
            }
        }
        Map<Long, BigDecimal> alreadyReturned = new java.util.HashMap<>();
        Map<Long, BigDecimal[]> alreadyAllocated = new java.util.HashMap<>();
        for (CreditDebitNote existing : noteRepository.findByOriginalInvoiceId(original.getId())) {
            if (java.util.Objects.equals(existing.getId(), excludedNoteId)) continue;
            if (existing.getStatus() == InvoiceStatus.CANCELLED) continue;
            if (existing.getLines() == null) continue;
            for (CreditDebitNoteLine line : existing.getLines()) {
                alreadyReturned.merge(line.getOriginalInvoiceLineId(), safe(line.getQuantity()), BigDecimal::add);
                var amounts=alreadyAllocated.computeIfAbsent(line.getOriginalInvoiceLineId(),k->new BigDecimal[]{BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO});
                BigDecimal[] values={safe(line.getTaxableAmount()),safe(line.getCgst()),safe(line.getSgst()),safe(line.getIgst()),safe(line.getCess())};
                for(int k=0;k<values.length;k++) amounts[k]=amounts[k].add(values[k]);
            }
        }

        BigDecimal taxable = BigDecimal.ZERO;
        BigDecimal cgst = BigDecimal.ZERO;
        BigDecimal sgst = BigDecimal.ZERO;
        BigDecimal igst = BigDecimal.ZERO;
        BigDecimal cess = BigDecimal.ZERO;
        Map<Long, BigDecimal> requestedByLine = new java.util.HashMap<>();
        List<CreditDebitNoteLine> calculatedLines = new ArrayList<>();
        for (CreditDebitNoteLine requested : note.getLines()) {
            if (requested.getOriginalInvoiceLineId() == null || requested.getQuantity() == null
                    || requested.getQuantity().signum() <= 0) {
                throw badRequest("Each returned line needs an original invoice line and a positive quantity");
            }
            TaxInvoiceLine originalLine = originalLines.get(requested.getOriginalInvoiceLineId());
            if (originalLine == null || originalLine.getProductId() == null
                    || originalLine.getQuantity() == null || originalLine.getQuantity().signum() <= 0) {
                throw badRequest("A return line does not match a returnable product line on the original invoice");
            }
            if(requestedByLine.containsKey(originalLine.getId())) throw badRequest("Combine duplicate return lines before saving");
            BigDecimal requestedQuantity = requestedByLine.merge(
                    originalLine.getId(), requested.getQuantity(), BigDecimal::add);
            BigDecimal returnedBefore = alreadyReturned.getOrDefault(originalLine.getId(), BigDecimal.ZERO);
            BigDecimal available = originalLine.getQuantity().subtract(returnedBefore);
            if (requestedQuantity.compareTo(available) > 0) {
                throw conflict("Return quantity exceeds the unreturned quantity for "
                        + originalLine.getDescription());
            }
            BigDecimal ratio = requested.getQuantity()
                    .divide(originalLine.getQuantity(), 10, RoundingMode.HALF_UP);
            CreditDebitNoteLine line = new CreditDebitNoteLine();
            line.setOriginalInvoiceLineId(originalLine.getId());
            line.setProductId(originalLine.getProductId());
            line.setDescription(originalLine.getDescription());
            line.setHsnSacCode(originalLine.getHsnSacCode());
            line.setQuantity(requested.getQuantity());
            line.setRate(originalLine.getRate());
            line.setGstRate(safe(originalLine.getGstRate()));
            line.setCessRate(safe(originalLine.getCessRate()));
            line.setTaxableAmount(safe(originalLine.getTaxableAmount())
                    .multiply(ratio).setScale(2, RoundingMode.HALF_UP));
            line.setCgst(safe(originalLine.getCgst()).multiply(ratio).setScale(2, RoundingMode.HALF_UP));
            line.setSgst(safe(originalLine.getSgst()).multiply(ratio).setScale(2, RoundingMode.HALF_UP));
            line.setIgst(safe(originalLine.getIgst()).multiply(ratio).setScale(2, RoundingMode.HALF_UP));
            line.setCess(safe(originalLine.getCess()).multiply(ratio).setScale(2, RoundingMode.HALF_UP));
            if(requestedQuantity.compareTo(available)==0) {
                var previous=alreadyAllocated.getOrDefault(originalLine.getId(),new BigDecimal[]{BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO});
                line.setTaxableAmount(safe(originalLine.getTaxableAmount()).subtract(previous[0]));
                line.setCgst(safe(originalLine.getCgst()).subtract(previous[1]));line.setSgst(safe(originalLine.getSgst()).subtract(previous[2]));
                line.setIgst(safe(originalLine.getIgst()).subtract(previous[3]));line.setCess(safe(originalLine.getCess()).subtract(previous[4]));
            }
            calculatedLines.add(line);
            taxable = taxable.add(line.getTaxableAmount());
            cgst = cgst.add(line.getCgst());
            sgst = sgst.add(line.getSgst());
            igst = igst.add(line.getIgst());
            cess = cess.add(line.getCess());
        }
        note.setLines(calculatedLines);
        note.setTaxableAmount(taxable);
        note.setCgst(cgst);
        note.setSgst(sgst);
        note.setIgst(igst);
        note.setCess(cess);
        note.setTotal(taxable.add(cgst).add(sgst).add(igst).add(cess));
    }

    private void applyReturnEffects(CreditDebitNote note) {
        if (accountRepository == null || productRepository == null || journalEntryRepository == null
                || financialYearRepository == null || accountingPeriodRepository == null) {
            throw new IllegalStateException("Return accounting dependencies are not configured");
        }
        boolean salesReturn = "SALES".equalsIgnoreCase(note.getTransactionType());
        if (com.vpm.Accounts.security.TenantContext.get() != null) {
            invoiceRepository.lockForReturn(note.getOriginalInvoiceId(),com.vpm.Accounts.security.TenantContext.require())
                    .orElseThrow(()->notFound("Original GST invoice not found"));
        }
        TaxInvoice original = findInvoice(note.getOriginalInvoiceId());
        Account party = accountRepository.findFirstByNameIgnoreCase(original.getCustomerName())
                .orElseThrow(() -> badRequest("Customer or supplier ledger account is required to confirm this return"));
        Account salesOrPurchase = accountRepository
                .findFirstByNameIgnoreCase(salesReturn ? "Sales" : "Purchases")
                .orElseThrow(() -> badRequest("Required Sales or Purchases ledger account was not found"));

        for (CreditDebitNoteLine line : note.getLines()) {
            Product product = productRepository.findById(line.getProductId())
                    .orElseThrow(() -> notFound("Return product not found: " + line.getProductId()));
            BigDecimal currentStock = safe(product.getCurrentStockQuantity());
            if (salesReturn) {
                product.setCurrentStockQuantity(currentStock.add(line.getQuantity()));
            } else {
                if (currentStock.compareTo(line.getQuantity()) < 0) {
                    throw conflict("Purchase return quantity exceeds available stock for " + line.getDescription());
                }
                product.setCurrentStockQuantity(currentStock.subtract(line.getQuantity()));
            }
            productRepository.save(product);
        }

        FinancialYear financialYear = financialYearRepository
                .findFirstByStartDateLessThanEqualAndEndDateGreaterThanEqual(
                        note.getNoteDate(), note.getNoteDate())
                .orElseThrow(() -> badRequest("No financial year exists for return date: " + note.getNoteDate()));
        if (financialYear.isClosed()) {
            throw conflict("Financial year " + financialYear.getName() + " is closed");
        }
        AccountingPeriod accountingPeriod = accountingPeriodRepository
                .findFirstByFinancialYear_IdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                        financialYear.getId(), note.getNoteDate(), note.getNoteDate())
                .orElseThrow(() -> badRequest("No accounting period exists for return date: " + note.getNoteDate()));
        if (accountingPeriod.isClosed()) {
            throw conflict("Accounting period " + accountingPeriod.getName() + " is closed");
        }

        JournalEntry journal = new JournalEntry();
        journal.setVoucherNumber(note.getNoteNumber());
        journal.setEntryDate(note.getNoteDate());
        journal.setFinancialYear(financialYear);
        journal.setAccountingPeriod(accountingPeriod);
        journal.setDescription((salesReturn ? "Sales return - " : "Purchase return - ")
                + original.getCustomerName() + " (" + note.getNoteNumber() + ")");

        List<JournalEntryLine> journalLines = new ArrayList<>();
        if (salesReturn) {
            addReturnJournalLine(journalLines, journal, salesOrPurchase, note.getTaxableAmount(), BigDecimal.ZERO);
            addReturnTaxLine(journalLines, journal, "Output CGST", note.getCgst(), true);
            addReturnTaxLine(journalLines, journal, "Output SGST", note.getSgst(), true);
            addReturnTaxLine(journalLines, journal, "Output IGST", note.getIgst(), true);
            addReturnTaxLine(journalLines, journal, "Output GST Cess", note.getCess(), true);
            addReturnJournalLine(journalLines, journal, party, BigDecimal.ZERO, note.getTotal());
        } else {
            addReturnJournalLine(journalLines, journal, party, note.getTotal(), BigDecimal.ZERO);
            addReturnJournalLine(journalLines, journal, salesOrPurchase, BigDecimal.ZERO, note.getTaxableAmount());
            addReturnTaxLine(journalLines, journal, "Input CGST", note.getCgst(), false);
            addReturnTaxLine(journalLines, journal, "Input SGST", note.getSgst(), false);
            addReturnTaxLine(journalLines, journal, "Input IGST", note.getIgst(), false);
            addReturnTaxLine(journalLines, journal, "Input GST Cess", note.getCess(), false);
        }
        journal.setLines(journalLines);
        journalEntryRepository.save(journal);
    }

    private void addReturnTaxLine(
            List<JournalEntryLine> lines, JournalEntry journal, String accountName,
            BigDecimal amount, boolean debit) {
        if (safe(amount).signum() == 0) return;
        Account account = accountRepository.findFirstByNameIgnoreCase(accountName)
                .orElseThrow(() -> badRequest("GST ledger account not found: " + accountName));
        addReturnJournalLine(lines, journal, account,
                debit ? amount : BigDecimal.ZERO, debit ? BigDecimal.ZERO : amount);
    }

    private void addReturnJournalLine(
            List<JournalEntryLine> lines, JournalEntry journal, Account account,
            BigDecimal debit, BigDecimal credit) {
        JournalEntryLine line = new JournalEntryLine();
        line.setAccount(account);
        line.setDebit(safe(debit));
        line.setCredit(safe(credit));
        line.setJournalEntry(journal);
        lines.add(line);
    }

    private void validatePeriodOpen(LocalDate date) {
        for (TaxPeriod period : periodRepository.findAll()) {
            if (period.isLocked() && period.getStartDate() != null && period.getEndDate() != null
                    && !date.isBefore(period.getStartDate()) && !date.isAfter(period.getEndDate())) {
                throw conflict("Tax period is locked. Transactions cannot be modified.");
            }
        }
    }

    private TaxReconciliationDTO buildReconciliation(TaxPeriod period) {
        if (period.getStartDate() == null || period.getEndDate() == null) {
            throw badRequest("Tax period must have start and end dates before reconciliation");
        }
        String financialYear = period.getFinancialYear();
        if (financialYear == null || financialYear.isBlank() || period.getMonth() == null) {
            throw badRequest("Tax period must have financial year and month for reconciliation");
        }
        List<GSTReturn> declaredReturns =
                returnRepository.findAllByFinancialYearAndMonth(financialYear, period.getMonth());
        if (declaredReturns.isEmpty()) {
            throw notFound("Filed GST return not found for this tax period");
        }
        List<TaxInvoice> invoices = invoiceRepository.findByInvoiceDateBetweenAndStatusIn(
                period.getStartDate(), period.getEndDate(), RETURNABLE_STATUSES);
        BigDecimal taxable = BigDecimal.ZERO;
        BigDecimal tax = BigDecimal.ZERO;
        String selectedGstin=declaredReturns.stream().map(GSTReturn::getGstin).filter(java.util.Objects::nonNull).distinct().count()==1
                ? declaredReturns.stream().map(GSTReturn::getGstin).filter(java.util.Objects::nonNull).findFirst().orElse(null):null;
        if(selectedGstin==null)throw badRequest("Use the registration-specific workspace to compare returns from multiple GSTINs");
        for (TaxInvoice invoice : invoices) {
            if (!"SALES".equalsIgnoreCase(invoice.getTransactionType()) || !selectedGstin.equalsIgnoreCase(invoice.getSupplierGSTIN())) continue;
            taxable = taxable.add(safe(invoice.getTaxableAmount()));
            tax = tax.add(safe(invoice.getCgst())).add(safe(invoice.getSgst()))
                    .add(safe(invoice.getIgst())).add(safe(invoice.getCess()));
        }
        List<CreditDebitNote> notes = noteRepository.findByNoteDateBetweenAndStatus(
                period.getStartDate(), period.getEndDate(), InvoiceStatus.CONFIRMED);
        for (CreditDebitNote note : notes) {
            if (!"SALES".equalsIgnoreCase(note.getTransactionType())) continue;
            if(!selectedGstin.equalsIgnoreCase(findInvoice(note.getOriginalInvoiceId()).getSupplierGSTIN()))continue;
            BigDecimal adjustment = isCreditNote(note)
                    ? BigDecimal.valueOf(-1)
                    : BigDecimal.ONE;
            taxable = taxable.add(safe(note.getTaxableAmount()).multiply(adjustment));
            BigDecimal noteTax = safe(note.getCgst()).add(safe(note.getSgst()))
                    .add(safe(note.getIgst())).add(safe(note.getCess()));
            tax = tax.add(noteTax.multiply(adjustment));
        }
        BigDecimal declaredTaxable = BigDecimal.ZERO;
        BigDecimal declaredTax = BigDecimal.ZERO;
        for (GSTReturn declared : declaredReturns) {
            declaredTaxable = declaredTaxable.add(safe(declared.getOutwardTaxable()));
            declaredTax = declaredTax.add(safe(declared.getOutwardCGST()))
                    .add(safe(declared.getOutwardSGST()))
                    .add(safe(declared.getOutwardIGST()))
                    .add(safe(declared.getOutwardCess()));
        }
        TaxReconciliationDTO dto = new TaxReconciliationDTO();
        dto.setPeriodId(period.getId());
        dto.setStatus(period.getReconciliationStatus());
        dto.setInvoiceTaxable(taxable);
        dto.setReturnTaxable(declaredTaxable);
        dto.setTaxableDifference(taxable.subtract(declaredTaxable));
        dto.setInvoiceTax(tax);
        dto.setReturnTax(declaredTax);
        dto.setTaxDifference(tax.subtract(declaredTax));
        return dto;
    }

    private YearMonth yearMonth(int year, int month) {
        try {
            return YearMonth.of(year, month);
        } catch (DateTimeException exception) {
            throw badRequest("A valid year and month are required");
        }
    }

    private void validateRange(LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to)) {
            throw badRequest("A valid from date on or before the to date is required");
        }
    }

    private BigDecimal safe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private void requireGstEnabled() {
        boolean enabled = tenantTaxSettingsRepository != null
                && tenantTaxSettingsRepository.findFirstByOrderByIdAsc()
                        .map(TenantTaxSettings::isGstEnabled).orElse(false);
        if (!enabled) {
            throw conflict("GST is disabled for this tenant. Enable it in Settings before using GST endpoints.");
        }
    }

    private boolean isNegative(BigDecimal value) {
        return value != null && value.signum() < 0;
    }

    private boolean isCreditNote(CreditDebitNote note) {
        return note.getNoteType() == com.vpm.Accounts.Enum.NoteType.CREDIT
                || note.getNoteType() == com.vpm.Accounts.Enum.NoteType.CREDIT_NOTE;
    }

    private boolean hasActiveNotes(Long invoiceId) {
        return noteRepository.findByOriginalInvoiceId(invoiceId).stream()
                .anyMatch(note -> note.getStatus() != InvoiceStatus.CANCELLED);
    }

    private void requireGatewaySuccess(String status, String operation) {
        if (status == null || status.isBlank()
                || List.of("FAILED", "FAILURE", "ERROR", "REJECTED")
                .contains(status.trim().toUpperCase())) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "GST gateway did not confirm " + operation);
        }
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    private ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private ResponseStatusException unavailable(String message) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, message);
    }
}
