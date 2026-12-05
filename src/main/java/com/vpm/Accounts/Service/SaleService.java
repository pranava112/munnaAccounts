package com.vpm.Accounts.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.NonNull;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.vpm.Accounts.Entity.Account;
import com.vpm.Accounts.Entity.AccountType;
import com.vpm.Accounts.Entity.AccountingPeriod;
import com.vpm.Accounts.Entity.FinancialYear;
import com.vpm.Accounts.Entity.JournalEntry;
import com.vpm.Accounts.Entity.JournalEntryLine;
import com.vpm.Accounts.Entity.Product;
import com.vpm.Accounts.Entity.Sale;
import com.vpm.Accounts.Entity.SaleItem;
import com.vpm.Accounts.Service.GST.GSTCalculationService;
import com.vpm.Accounts.Enum.InventoryVoucherType;
import com.vpm.Accounts.Service.Inventory.InventoryLedgerService;
import com.vpm.Accounts.Repository.AccountRepository;
import com.vpm.Accounts.Repository.AccountingPeriodRepository;
import com.vpm.Accounts.Repository.FinancialYearRepository;
import com.vpm.Accounts.Repository.JournalEntryRepository;
import com.vpm.Accounts.Repository.JournalEntryLineRepository;
import com.vpm.Accounts.Repository.ProductRepository;
import com.vpm.Accounts.Repository.SaleRepository;
import com.vpm.Accounts.Service.GST.TaxApiService;
import com.vpm.Accounts.security.TenantContext;

@Service
public class SaleService {

    @Autowired
    private ProductRepository productRepo;

    @Autowired
    private SaleRepository saleRepo;

    @Autowired
    private AccountRepository accountRepo;

    @Autowired
    private com.vpm.Accounts.Repository.PurchaseRepository purchaseRepo;

    private BigDecimal historicalCost(Product product, java.time.LocalDate date) {
        BigDecimal quantity = BigDecimal.ZERO;
        BigDecimal value = BigDecimal.ZERO;
        if (product.getOpeningStockDate() == null || !product.getOpeningStockDate().isAfter(date)) {
            quantity = zeroIfNull(product.getOpeningStockQuantity());
            value = zeroIfNull(product.getOpeningStockValue());
            if (value.signum() <= 0) quantity = BigDecimal.ZERO;
        }
        if (purchaseRepo != null) {
            for (com.vpm.Accounts.Entity.PurchaseItem item : purchaseRepo.findCostHistory(product.getId(), date)) {
                if (item.getQuantity() > 0 && item.getPrice() != null && item.getPrice().signum() > 0) {
                    BigDecimal units = BigDecimal.valueOf(item.getQuantity());
                    quantity = quantity.add(units);
                    value = value.add(item.getPrice().multiply(units));
                }
            }
        }
        if (quantity.signum() > 0 && value.signum() > 0) return value.divide(quantity, 2, java.math.RoundingMode.HALF_UP);
        BigDecimal fallback = zeroIfNull(product.getPurchasePrice());
        if (fallback.signum() <= 0) fallback = zeroIfNull(product.getCostPrice());
        if (fallback.signum() <= 0) throw new IllegalArgumentException("Enter a positive purchase cost before selling " + product.getName());
        return fallback;
    }


    @Autowired
    private JournalEntryRepository journalRepo;

    @Autowired
    private JournalEntryLineRepository journalLineRepo;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private FinancialYearRepository financialYearRepo;

    @Autowired
    private AccountingPeriodRepository accountingPeriodRepo;

    @Autowired
    private ProductService productService;

    @Autowired
    private InventoryLedgerService inventoryLedgerService;

    @Autowired
    private TaxApiService taxApiService;

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private static BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static BigDecimal[] splitIntraState(BigDecimal cgst, BigDecimal sgst, BigDecimal igst) {
        if (zeroIfNull(igst).signum() != 0) return new BigDecimal[]{zeroIfNull(cgst), zeroIfNull(sgst)};
        return GSTCalculationService.splitIntraStateTax(zeroIfNull(cgst).add(zeroIfNull(sgst)));
    }

    private BigDecimal gstBalancedTaxable(BigDecimal gross, BigDecimal taxable, BigDecimal cgst, BigDecimal sgst,
                                          BigDecimal igst, BigDecimal cess) {
        if (zeroIfNull(taxable).signum() > 0) {
            return zeroIfNull(taxable).setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal[] intraState = splitIntraState(cgst, sgst, igst);
        taxable = zeroIfNull(gross).subtract(intraState[0]).subtract(intraState[1])
                .subtract(zeroIfNull(igst)).subtract(zeroIfNull(cess));
        return taxable.setScale(2, RoundingMode.HALF_UP);
    }

    private Account findAccountByName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        return accountRepo.findFirstByName(name)
                .or(() -> accountRepo.findFirstByNameIgnoreCase(name))
                .orElse(null);
    }

    private Account findAccountByNames(String... names) {
        for (String name : names) {
            Account account = findAccountByName(name);
            if (account != null) {
                return account;
            }
        }
        return null;
    }

    private Account requireAccount(String name) {
        Account account = findAccountByName(name);
        if (account == null) {
            throw new IllegalArgumentException("Account not found: " + name);
        }
        return account;
    }

    private BigDecimal calculateSubtotal(Sale sale) {
        if (sale == null || sale.getItems() == null) {
            return BigDecimal.ZERO;
        }
        return sale.getItems().stream()
                .map(SaleItem::getTotal)
                .filter(total -> total != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal calculateDiscountAmount(Sale sale, BigDecimal subtotal) {
        return com.vpm.Accounts.Service.GST.GSTDiscount.calculate(sale!=null && (sale.isDiscountEnabled() || sale.getDiscountEnabled()),
                sale==null?null:sale.getDiscountType(),sale==null?null:sale.getDiscountValue(),subtotal);
    }

    private BigDecimal calculateCommissionAmount(Sale sale, BigDecimal baseValue) {
        if (sale == null || !(sale.isCommissionEnabled() || sale.getCommissionEnabled())) {
            return BigDecimal.ZERO;
        }
        BigDecimal value = zeroIfNull(sale.getCommissionValue());
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Commission cannot be negative");
        }
        String type = sale.getCommissionType() == null ? "PERCENTAGE" : sale.getCommissionType().trim().toUpperCase();
        if ("FIXED".equals(type) || "FIXED AMOUNT".equals(type)) {
            return value;
        }
        if (value.compareTo(HUNDRED) > 0) {
            throw new IllegalArgumentException("Commission percentage cannot exceed 100");
        }
        return baseValue.multiply(value).divide(HUNDRED, 2, RoundingMode.HALF_UP);
    }

    private void validateAndPrepareSale(Sale sale) {
        validateAndPrepareSale(sale, false);
    }

    private void validateAndPrepareSale(Sale sale, boolean preserveInvoicePrices) {
        if (sale == null) {
            throw new IllegalArgumentException("Sale is required");
        }
        if (sale.getItems() == null || sale.getItems().isEmpty()) {
            throw new IllegalArgumentException("At least one item is required");
        }
        if (sale.getCustomerName() == null || sale.getCustomerName().isBlank()) {
            throw new IllegalArgumentException("Customer is required");
        }
        if (sale.getDate() == null) {
            throw new IllegalArgumentException("Sale date is required");
        }

        FinancialYear financialYear = financialYearRepo
                .findFirstByStartDateLessThanEqualAndEndDateGreaterThanEqual(sale.getDate(), sale.getDate())
                .orElseThrow(() -> new IllegalArgumentException("No financial year exists for sale date: " + sale.getDate()));
        if (financialYear.isClosed()) {
            throw new IllegalStateException("Financial year " + financialYear.getName() + " is closed");
        }
        AccountingPeriod accountingPeriod = accountingPeriodRepo
                .findFirstByFinancialYear_IdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                        financialYear.getId(), sale.getDate(), sale.getDate())
                .orElseThrow(() -> new IllegalArgumentException("No accounting period exists for sale date: " + sale.getDate()));
        if (accountingPeriod.isClosed()) {
            throw new IllegalStateException("Accounting period " + accountingPeriod.getName() + " is closed");
        }

        Account registeredParty = findAccountByName(sale.getCustomerName());
        if (registeredParty != null && registeredParty.getPhoneNumber() != null
                && registeredParty.getPhoneNumber().matches("[0-9]{10}")) {
            sale.setPhoneNo(Long.valueOf(registeredParty.getPhoneNumber()));
        }
        BigDecimal subtotal = BigDecimal.ZERO;
        for (SaleItem item : sale.getItems()) {
            if (item == null || item.getProduct() == null || item.getProduct().getId() == null) {
                throw new IllegalArgumentException("Please select a valid product");
            }
            Product product = productRepo.findById(item.getProduct().getId())
                    .orElseThrow(() -> new IllegalArgumentException("Product not found: " + item.getProduct().getId()));
            if (!(product.isActive() || product.getActive())) {
                throw new IllegalArgumentException("Product is inactive: " + product.getName());
            }
            if (item.getQuantity() <= 0) {
                throw new IllegalArgumentException("Quantity must be greater than zero for product: " + product.getName());
            }
            if (item.getPrice() == null || item.getPrice().compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("Price cannot be negative for product: " + product.getName());
            }
            BigDecimal currentStock = zeroIfNull(product.getCurrentStockQuantity());
            BigDecimal requested = BigDecimal.valueOf(item.getQuantity());
            if (currentStock.compareTo(requested) < 0) {
                throw new IllegalArgumentException("Requested quantity exceeds available stock for product: " + product.getName());
            }

            item.setProduct(product);

            // TASK 4: Capture acquisition cost price snapshot at transaction time
            if (item.getCostPriceAtSale() == null) {
                item.setCostPriceAtSale(historicalCost(product, sale.getDate()));
            }

            if (!preserveInvoicePrices || item.getPrice() == null) {
                item.setPrice(product.getSellingPrice() != null ? product.getSellingPrice() : item.getPrice());
            }
            subtotal = subtotal.add(item.getPrice().multiply(requested));
        }

        sale.setSubtotal(subtotal);

        boolean discountEnabled = sale.isDiscountEnabled() || sale.getDiscountEnabled();
        sale.setDiscountEnabled(discountEnabled);
        if (discountEnabled) {
            sale.setDiscountAmount(calculateDiscountAmount(sale, subtotal));
            sale.setDiscountValue(zeroIfNull(sale.getDiscountValue()));
        } else {
            sale.setDiscountAmount(BigDecimal.ZERO);
            sale.setDiscountValue(BigDecimal.ZERO);
        }

        BigDecimal netAmount = subtotal.subtract(zeroIfNull(sale.getDiscountAmount()));
        sale.setNetAmount(netAmount);

        boolean commissionEnabled = sale.isCommissionEnabled() || sale.getCommissionEnabled();
        sale.setCommissionEnabled(commissionEnabled);
        if (commissionEnabled) {
            sale.setCommissionAmount(calculateCommissionAmount(sale, netAmount));
            sale.setCommissionValue(zeroIfNull(sale.getCommissionValue()));
        } else {
            sale.setCommissionAmount(BigDecimal.ZERO);
            sale.setCommissionValue(BigDecimal.ZERO);
        }

        boolean partialCash = sale.isPartialCashEnabled() || sale.getPartialCashEnabled();
        sale.setPartialCashEnabled(partialCash);
        if (partialCash) {
            BigDecimal cashPaid = zeroIfNull(sale.getCashPaid());
            if (cashPaid.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("Cash paid cannot be negative");
            }
            sale.setCashPaid(cashPaid);
        } else {
            sale.setCashPaid(BigDecimal.ZERO);
        }
    }

    private BigDecimal customerReceivable(Sale sale) {
        BigDecimal invoiceTotal = zeroIfNull(sale.getGrandTotal());
        if (zeroIfNull(sale.getGstTaxableAmount()).signum() == 0
                && zeroIfNull(sale.getGstTotal()).signum() == 0) {
            invoiceTotal = zeroIfNull(sale.getNetAmount());
        }
        return invoiceTotal.subtract(zeroIfNull(sale.getCommissionAmount()))
                .max(BigDecimal.ZERO)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal availableCustomerCredit(String customerName, boolean lockAccount) {
        if (customerName == null || customerName.isBlank()) return BigDecimal.ZERO;
        Account account = lockAccount
                ? accountRepo.findAllByNameIgnoreCaseForUpdate(customerName.trim())
                        .stream().findFirst().orElse(null)
                : findAccountByName(customerName);
        if (account == null) return BigDecimal.ZERO;
        return zeroIfNull(journalLineRepo.findCreditBalanceByAccountId(account.getId()))
                .max(BigDecimal.ZERO)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private void prepareSaleSettlement(Sale sale, boolean applyAvailableCredit) {
        BigDecimal receivable = customerReceivable(sale);
        BigDecimal cashPaid = zeroIfNull(sale.getCashPaid())
                .setScale(2, RoundingMode.HALF_UP);
        if (cashPaid.signum() < 0 || cashPaid.compareTo(receivable) > 0) {
            throw new IllegalArgumentException(
                    "Cash paid cannot exceed the invoice amount due after commission");
        }
        BigDecimal availableCredit = applyAvailableCredit
                ? availableCustomerCredit(sale.getCustomerName(), true)
                : BigDecimal.ZERO;
        BigDecimal appliedCredit = availableCredit.min(receivable.subtract(cashPaid))
                .max(BigDecimal.ZERO)
                .setScale(2, RoundingMode.HALF_UP);
        if (applyAvailableCredit) {
            sale.setCreditAppliedAmount(appliedCredit);
        }
        // Keep the full invoice receivable in the journal. Existing customer credits
        // already reduce the party ledger; this field records only the bill allocation.
        sale.setCreditAmount(receivable.subtract(cashPaid).setScale(2, RoundingMode.HALF_UP));
    }

    @Transactional(readOnly = true)
    public BigDecimal getAvailableCustomerCredit(String customerName) {
        return availableCustomerCredit(customerName, false);
    }

    private void restoreStockForSale(Sale sale) {
        if (sale == null || sale.getItems() == null) return;
        for (SaleItem item : sale.getItems()) {
            if (item == null || item.getProduct() == null) continue;
            Product product = productRepo.findById(item.getProduct().getId())
                    .orElseThrow(() -> new IllegalArgumentException("Product not found: " + item.getProduct().getId()));
            product.setCurrentStockQuantity(zeroIfNull(product.getCurrentStockQuantity()).add(BigDecimal.valueOf(item.getQuantity())));
            productRepo.save(product);
        }
    }

    private void reduceStockForSale(Sale sale) {
        if (sale == null || sale.getItems() == null) return;
        for (SaleItem item : sale.getItems()) {
            if (item == null || item.getProduct() == null) continue;
            Product product = productRepo.findById(item.getProduct().getId())
                    .orElseThrow(() -> new IllegalArgumentException("Product not found: " + item.getProduct().getId()));
            BigDecimal currentStock = zeroIfNull(product.getCurrentStockQuantity());
            BigDecimal quantity = BigDecimal.valueOf(item.getQuantity());
            if (currentStock.compareTo(quantity) < 0) {
                throw new IllegalArgumentException("Requested quantity exceeds available stock for product: " + product.getName());
            }
            product.setCurrentStockQuantity(currentStock.subtract(quantity));
            productRepo.save(product);
        }
    }

    private void buildJournalEntry(Sale sale) {
        Account salesAcc = requireAccount("Sales");
        Account cashAcc = findAccountByNames("Cash", "Cash-in-hand", "Cash In Hand");

        JournalEntry journal = journalRepo.findFirstByVoucherNumber(sale.getVoucherNumber()).orElseGet(JournalEntry::new);
        journal.setVoucherType("SALES");
        journal.setVoucherNumber(sale.getVoucherNumber());
        journal.setEntryDate(sale.getDate());
        FinancialYear financialYear = financialYearRepo
                .findFirstByStartDateLessThanEqualAndEndDateGreaterThanEqual(sale.getDate(), sale.getDate())
                .orElseThrow(() -> new IllegalArgumentException("No financial year exists for sale date: " + sale.getDate()));
        journal.setFinancialYear(financialYear);
        accountingPeriodRepo
                .findFirstByFinancialYear_IdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                        financialYear.getId(), sale.getDate(), sale.getDate())
                .ifPresent(journal::setAccountingPeriod);
        journal.setDescription(
                sale.getDescription() == null || sale.getDescription().isBlank()
                        ? "Sales Entry - " + sale.getCustomerName()
                        : sale.getDescription().trim());

        List<JournalEntryLine> lines = new ArrayList<>();
        boolean gstEnabledForSale = zeroIfNull(sale.getGstTaxableAmount()).signum() > 0
                || zeroIfNull(sale.getGstTotal()).signum() > 0;

        if (sale.isPartialCashEnabled() || sale.getPartialCashEnabled()) {
            BigDecimal cashPaid = zeroIfNull(sale.getCashPaid());
            if (cashPaid.compareTo(BigDecimal.ZERO) > 0) {
                if (cashAcc == null) throw new IllegalArgumentException("Cash account not found");
                JournalEntryLine cashLine = new JournalEntryLine();
                cashLine.setAccount(cashAcc);
                cashLine.setDebit(cashPaid);
                cashLine.setCredit(BigDecimal.ZERO);
                cashLine.setJournalEntry(journal);
                lines.add(cashLine);
            }

            BigDecimal creditAmount = zeroIfNull(sale.getCreditAmount());
            if (creditAmount.compareTo(BigDecimal.ZERO) > 0) {
                Account debtorAccount = findAccountByName(sale.getCustomerName());
                if (debtorAccount == null) debtorAccount = cashAcc;
                if (debtorAccount == null) throw new IllegalArgumentException("Customer or Cash account not found");

                JournalEntryLine customerLine = new JournalEntryLine();
                customerLine.setAccount(debtorAccount);
                customerLine.setDebit(creditAmount);
                customerLine.setCredit(BigDecimal.ZERO);
                customerLine.setJournalEntry(journal);
                lines.add(customerLine);
            }
        } else {
            BigDecimal customerDr = gstEnabledForSale
                    ? zeroIfNull(sale.getGrandTotal()).subtract(zeroIfNull(sale.getCommissionAmount()))
                    : zeroIfNull(sale.getNetAmount());
            if (customerDr.compareTo(BigDecimal.ZERO) > 0) {
                Account debtorAccount = findAccountByName(sale.getCustomerName());
                if (debtorAccount == null) debtorAccount = cashAcc;
                if (debtorAccount == null) throw new IllegalArgumentException("Customer or Cash account not found");

                JournalEntryLine customerLine = new JournalEntryLine();
                customerLine.setAccount(debtorAccount);
                customerLine.setDebit(customerDr);
                customerLine.setCredit(BigDecimal.ZERO);
                customerLine.setJournalEntry(journal);
                lines.add(customerLine);
            }
        }

        if (sale.isDiscountEnabled() || sale.getDiscountEnabled()) {
            BigDecimal discount = zeroIfNull(sale.getDiscountAmount());
            if (discount.compareTo(BigDecimal.ZERO) > 0) {
                Account discountAcc = findAccountByNames("Discount Allowed", "Discount", "discount");
                if (discountAcc == null) throw new IllegalArgumentException("Account not found: Discount");
                BigDecimal discountForJournal = discount;
                if (gstEnabledForSale) {
                    BigDecimal taxable = zeroIfNull(sale.getGstTaxableAmount());
                    BigDecimal totalTax = zeroIfNull(sale.getGstCgst())
                            .add(zeroIfNull(sale.getGstSgst()))
                            .add(zeroIfNull(sale.getGstIgst()))
                            .add(zeroIfNull(sale.getGstCess()));
                    if (taxable.signum() > 0 && totalTax.signum() > 0) {
                        BigDecimal effectiveTaxRate = totalTax.divide(
                                taxable, 8, RoundingMode.HALF_UP);
                        discountForJournal = discount.divide(
                                BigDecimal.ONE.add(effectiveTaxRate),
                                2, RoundingMode.HALF_UP);
                    }
                }
                JournalEntryLine discountLine = new JournalEntryLine();
                discountLine.setAccount(discountAcc);
                discountLine.setDebit(discountForJournal);
                discountLine.setCredit(BigDecimal.ZERO);
                discountLine.setJournalEntry(journal);
                lines.add(discountLine);
            }
        }

        if (sale.isCommissionEnabled() || sale.getCommissionEnabled()) {
            BigDecimal commission = zeroIfNull(sale.getCommissionAmount());
            if (commission.compareTo(BigDecimal.ZERO) > 0) {
                Account commissionExpenseAcc = findAccountByNames("Commission Expense", "Commission", "commission");
                if (commissionExpenseAcc == null) throw new IllegalArgumentException("Account not found: Commission");
                JournalEntryLine commissionLine = new JournalEntryLine();
                commissionLine.setAccount(commissionExpenseAcc);
                commissionLine.setDebit(commission);
                commissionLine.setCredit(BigDecimal.ZERO);
                commissionLine.setJournalEntry(journal);
                lines.add(commissionLine);
            }
        }

        JournalEntryLine salesLine = new JournalEntryLine();
        salesLine.setAccount(salesAcc);
        salesLine.setDebit(BigDecimal.ZERO);
        if (gstEnabledForSale) {
            BigDecimal debitBeforeSalesAndTax = lines.stream()
                    .map(JournalEntryLine::getDebit)
                    .map(SaleService::zeroIfNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal taxCredits = zeroIfNull(sale.getGstCgst())
                    .add(zeroIfNull(sale.getGstSgst()))
                    .add(zeroIfNull(sale.getGstIgst()))
                    .add(zeroIfNull(sale.getGstCess()));
            salesLine.setCredit(debitBeforeSalesAndTax.subtract(taxCredits)
                    .setScale(2, RoundingMode.HALF_UP));
        } else {
            salesLine.setCredit(zeroIfNull(sale.getSubtotal()));
        }
        salesLine.setJournalEntry(journal);
        lines.add(salesLine);

        if (gstEnabledForSale) {
            BigDecimal[] intraState = splitIntraState(sale.getGstCgst(), sale.getGstSgst(), sale.getGstIgst());
            addTaxCredit(lines, journal, "Output CGST", intraState[0]);
            addTaxCredit(lines, journal, "Output SGST", intraState[1]);
            addTaxCredit(lines, journal, "Output IGST", zeroIfNull(sale.getGstIgst()));
            addTaxCredit(lines, journal, "Output GST Cess", zeroIfNull(sale.getGstCess()));
        }

        BigDecimal totalDebit = BigDecimal.ZERO;
        BigDecimal totalCredit = BigDecimal.ZERO;
        for (JournalEntryLine line : lines) {
            totalDebit = totalDebit.add(zeroIfNull(line.getDebit()));
            totalCredit = totalCredit.add(zeroIfNull(line.getCredit()));
        }
        if (totalDebit.compareTo(totalCredit) != 0) {
            throw new IllegalStateException("Unbalanced journal entry for sale: debit=" + totalDebit + ", credit=" + totalCredit);
        }

        journal.getLines().clear();
        journal.getLines().addAll(lines);
        journalRepo.save(journal);
    }

    private void addTaxCredit(List<JournalEntryLine> lines, JournalEntry journal, String accountName, BigDecimal amount) {
        if (amount.signum() <= 0) return;
        Account taxAccount = accountRepo.findFirstByNameIgnoreCase(accountName).orElseGet(() -> {
            Account created = new Account();
            created.setName(accountName);
            created.setType(AccountType.LIABILITY);
            created.setAccountGroup("DUTIES_TAXES");
            created.setBalance(BigDecimal.ZERO);
            return accountRepo.save(created);
        });
        JournalEntryLine line = new JournalEntryLine();
        line.setAccount(taxAccount);
        line.setDebit(BigDecimal.ZERO);
        line.setCredit(amount);
        line.setJournalEntry(journal);
        lines.add(line);
    }

    @Transactional
    public Sale saveSale(Sale sale) {
        return persistSale(sale, false);
    }

    @Transactional
    public Sale saveSaleFromInvoice(Sale sale) {
        return persistSale(sale, true);
    }

    private Sale persistSale(Sale sale, boolean preserveInvoicePrices) {
        inventoryLedgerService.initialize();
        sale.setCreditAppliedAmount(BigDecimal.ZERO);
        if (sale.getItems() != null) sale.getItems().forEach(item -> item.setCostPriceAtSale(null));
        validateAndPrepareSale(sale, preserveInvoicePrices);
        for (SaleItem item : sale.getItems()) {
            item.setSale(sale);
        }
        Long tenantId = TenantContext.require();
        int year = sale.getDate().getYear();
        sale.setVoucherNumber(null);
        reduceStockForSale(sale);
        Sale savedSale = saleRepo.saveAndFlush(sale);
        savedSale.setVoucherNumber(String.format("SV-%d-%d-%06d", tenantId, year, savedSale.getId()));
        savedSale = saleRepo.saveAndFlush(savedSale);
        taxApiService.syncSaleTax(savedSale);
        prepareSaleSettlement(savedSale, !preserveInvoicePrices
                && savedSale.isApplyAvailableCustomerCredit());
        savedSale = saleRepo.saveAndFlush(savedSale);
        buildJournalEntry(savedSale);
        postSaleLedgerMovements(savedSale.getItems(), savedSale.getVoucherNumber(), false);
        return savedSale;
    }

    @Async("accountExecutor")
    public CompletableFuture<Sale> saveSaleAsync(Sale sale) {
        return CompletableFuture.completedFuture(transactionTemplate.execute(status -> saveSale(sale)));
    }

    public List<Sale> getAll() {
        return saleRepo.findAll();
    }

    @Async("accountExecutor")
    public CompletableFuture<List<Sale>> getAllAsync() {
        return CompletableFuture.completedFuture(getAll());
    }

    public Sale getSaleById(@NonNull Long id) {
        return saleRepo.findById(id).orElseThrow(() -> new RuntimeException("Sale not found"));
    }

    @Async("accountExecutor")
    public CompletableFuture<Sale> getSaleByIdAsync(@NonNull Long id) {
        return CompletableFuture.completedFuture(getSaleById(id));
    }

    @Transactional
    public Sale updateSale(@NonNull Long id, Sale newSale) {
        Sale existing = saleRepo.findForSettlement(id).orElseThrow(() -> new IllegalArgumentException("Sale not found"));
        inventoryLedgerService.initialize();
        List<SaleItem> oldItems = new ArrayList<>(existing.getItems());
        journalRepo.findFirstByVoucherNumber(existing.getVoucherNumber()).ifPresent(journal -> {
            if ((journal.getFinancialYear() != null && journal.getFinancialYear().isClosed())
                    || (journal.getAccountingPeriod() != null && journal.getAccountingPeriod().isClosed())) {
                throw new IllegalArgumentException("This invoice belongs to a closed accounting period");
            }
        });
        if ((zeroIfNull(existing.getSettledAmount()).signum() > 0
                || zeroIfNull(existing.getCreditAppliedAmount()).signum() > 0)
                && !java.util.Objects.equals(existing.getCustomerName(), newSale.getCustomerName())) {
            throw new IllegalArgumentException("Remove bill allocations before changing the customer");
        }
        restoreStockForSale(existing);
        for (SaleItem item : newSale.getItems()) {
            SaleItem previous = existing.getItems().stream().filter(old ->
                    old.getProduct().getId().equals(item.getProduct().getId())).findFirst().orElse(null);
            item.setCostPriceAtSale(previous == null ? null : previous.getCostPriceAtSale());
        }
        newSale.setCreditAppliedAmount(zeroIfNull(existing.getCreditAppliedAmount()));
        validateAndPrepareSale(newSale, true);
        for (SaleItem item : newSale.getItems()) {
            existing.getItems().stream().filter(old -> old.getProduct().getId().equals(item.getProduct().getId())
                    && old.getCostPriceAtSale() == null).findFirst().ifPresent(old -> item.setCostPriceAtSale(null));
        }
        newSale.setVoucherNumber(existing.getVoucherNumber());
        reduceStockForSale(newSale);

        if(newSale.getGstRegistrationId()!=null) existing.setGstRegistrationId(newSale.getGstRegistrationId());
        existing.setCustomerName(newSale.getCustomerName());
        existing.setDate(newSale.getDate());
        existing.setDescription(newSale.getDescription());
        existing.setPhoneNo(newSale.getPhoneNo());
        existing.setVoucherNumber(newSale.getVoucherNumber());
        existing.setSubtotal(newSale.getSubtotal());
        existing.setDiscountEnabled(newSale.isDiscountEnabled() || newSale.getDiscountEnabled());
        existing.setDiscountType(newSale.getDiscountType());
        existing.setDiscountValue(newSale.getDiscountValue());
        existing.setDiscountAmount(newSale.getDiscountAmount());
        existing.setNetAmount(newSale.getNetAmount());
        existing.setCommissionEnabled(newSale.isCommissionEnabled() || newSale.getCommissionEnabled());
        existing.setCommissionType(newSale.getCommissionType());
        existing.setCommissionValue(newSale.getCommissionValue());
        existing.setCommissionAmount(newSale.getCommissionAmount());
        existing.setPartialCashEnabled(newSale.isPartialCashEnabled() || newSale.getPartialCashEnabled());
        existing.setCashPaid(newSale.getCashPaid());
        existing.setCreditAmount(newSale.getCreditAmount());

        List<SaleItem> updatedItems = new ArrayList<>();
        for (SaleItem item : newSale.getItems()) {
            item.setSale(existing);
            updatedItems.add(item);
        }
        existing.getItems().clear();
        existing.getItems().addAll(updatedItems);

        Sale updatedSale = saleRepo.save(existing);
        taxApiService.syncSaleTax(updatedSale);
        prepareSaleSettlement(updatedSale, false);
        if (customerReceivable(updatedSale).compareTo(
                zeroIfNull(existing.getSettledAmount())
                        .add(zeroIfNull(updatedSale.getCreditAppliedAmount()))
                        .add(zeroIfNull(updatedSale.getCashPaid()))) < 0) {
            throw new IllegalArgumentException("Invoice total cannot be less than its allocated payments");
        }
        updatedSale = saleRepo.save(updatedSale);
        buildJournalEntry(updatedSale);
        postSaleLedgerMovements(oldItems, existing.getVoucherNumber(), true);
        postSaleLedgerMovements(updatedSale.getItems(), updatedSale.getVoucherNumber(), false);
        return updatedSale;
    }

    @Async("accountExecutor")
    public CompletableFuture<Sale> updateSaleAsync(@NonNull Long id, Sale newSale) {
        return CompletableFuture.completedFuture(transactionTemplate.execute(status -> updateSale(id, newSale)));
    }

    @Transactional
    public String delete(@NonNull Long id) {
        Sale sale = saleRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Sale not found with ID: " + id));
        inventoryLedgerService.initialize();
        List<SaleItem> deletedItems = sale.getItems() == null
                ? List.of() : new ArrayList<>(sale.getItems());

        if (zeroIfNull(sale.getSettledAmount()).signum() > 0) throw new IllegalArgumentException("Remove settlement voucher allocations before deleting this bill");
        List<Long> affectedProductIds = new ArrayList<>();
        if (sale.getItems() != null) {
            for (SaleItem item : sale.getItems()) {
                if (item == null || item.getProduct() == null) continue;
                Long productId = item.getProduct().getId();
                if (productId != null && !affectedProductIds.contains(productId)) {
                    affectedProductIds.add(productId);
                }
            }
        }

        deleteJournalByVoucherNumber(sale.getVoucherNumber());
        taxApiService.cancelSourceInvoice("SALE", sale.getId());
        saleRepo.delete(sale);
        saleRepo.flush();
        affectedProductIds.forEach(productService::recalculateCurrentStockQuantity);
        postSaleLedgerMovements(deletedItems, sale.getVoucherNumber(), true);

        return "Sale and linked journal entry deleted successfully";
    }

    private void postSaleLedgerMovements(
            List<SaleItem> items, String voucherNumber, boolean reverse) {
        if (items == null) return;
        for (SaleItem item : items) {
            if (item == null || item.getProduct() == null || item.getProduct().getId() == null) continue;
            inventoryLedgerService.postExistingTransactionMovement(
                    item.getProduct().getId(),
                    BigDecimal.valueOf(item.getQuantity()),
                    item.getCostPriceAtSale(),
                    reverse,
                    reverse ? InventoryVoucherType.RETURN_IN : InventoryVoucherType.SALE,
                    voucherNumber == null ? "SALE-" + item.getProduct().getId() : voucherNumber,
                    reverse ? "Sale reversal" : "Sale stock issue");
        }
    }

    @Transactional
    public boolean deleteByVoucherNumber(String voucherNumber) {
        if (voucherNumber == null || voucherNumber.isBlank()) return false;
        Sale sale = saleRepo.findFirstByVoucherNumber(voucherNumber).orElse(null);
        if (sale == null) return false;
        delete(sale.getId());
        return true;
    }

    @Async("accountExecutor")
    @Transactional
    public CompletableFuture<String> deleteAsync(@NonNull Long id) {
        return CompletableFuture.completedFuture(delete(id));
    }

    private void deleteJournalByVoucherNumber(String voucherNumber) {
        if (voucherNumber == null || voucherNumber.isBlank()) return;
        journalRepo.deleteByVoucherNumber(voucherNumber);
        journalRepo.flush();
    }
}
