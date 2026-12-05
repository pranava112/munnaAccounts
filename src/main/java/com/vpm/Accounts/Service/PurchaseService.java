package com.vpm.Accounts.Service;



import java.math.BigDecimal;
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
import com.vpm.Accounts.Entity.Purchase;
import com.vpm.Accounts.Entity.PurchaseItem;
import com.vpm.Accounts.Service.GST.GSTCalculationService;
import com.vpm.Accounts.Enum.InventoryVoucherType;
import com.vpm.Accounts.Service.Inventory.InventoryLedgerService;
import com.vpm.Accounts.Repository.AccountRepository;
import com.vpm.Accounts.Repository.AccountingPeriodRepository;
import com.vpm.Accounts.Repository.FinancialYearRepository;
import com.vpm.Accounts.Repository.JournalEntryRepository;
import com.vpm.Accounts.Repository.JournalEntryLineRepository;
import com.vpm.Accounts.Repository.ProductRepository;
import com.vpm.Accounts.Repository.PurchaseRepository;
import com.vpm.Accounts.Service.GST.TaxApiService;
import com.vpm.Accounts.security.TenantContext;



@Service

public class PurchaseService {

    @Autowired
    private PurchaseRepository purchaseRepo;

    @Autowired
    private ProductRepository productRepo;

    @Autowired
    private InventoryLedgerService inventoryLedgerService;

    @Autowired
    private AccountRepository accountRepo;

    @Autowired
    private JournalEntryLineRepository journalLineRepo;

    private void populateRegisteredPhone(Purchase purchase) {
        if (purchase == null || purchase.getSupplierName() == null) return;
        Account account = findAccountByName(purchase.getSupplierName());
        if (account != null && account.getPhoneNumber() != null && account.getPhoneNumber().matches("[0-9]{10}")) {
            purchase.setPhoneNo(Long.valueOf(account.getPhoneNumber()));
        }
    }

    private void ensureInvoiceOpen(String voucher) {
        journalRepo.findFirstByVoucherNumber(voucher).ifPresent(journal -> {
            if ((journal.getFinancialYear() != null && journal.getFinancialYear().isClosed())
                    || (journal.getAccountingPeriod() != null && journal.getAccountingPeriod().isClosed())) {
                throw new IllegalArgumentException("This invoice belongs to a closed accounting period");
            }
        });
    }

    @Autowired
    private JournalEntryRepository journalRepo;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private FinancialYearRepository financialYearRepo;

    @Autowired
    private AccountingPeriodRepository accountingPeriodRepo;

    @Autowired
    private ProductService productService;

    @Autowired
    private TaxApiService taxApiService;





    // =========================================================

    // COMMON METHODS

    // =========================================================



    private Account findAccountByName(String name) {



        if (name == null || name.isBlank()) {

            return null;

        }

        return accountRepo.findFirstByNameIgnoreCase(name)

                .orElse(null);

    }

    private BigDecimal availableSupplierCredit(String supplierName, boolean lockAccount) {
        if (supplierName == null || supplierName.isBlank()) return BigDecimal.ZERO;
        Account supplier = lockAccount
                ? accountRepo.findAllByNameIgnoreCaseForUpdate(supplierName.trim())
                        .stream().findFirst().orElse(null)
                : findAccountByName(supplierName);
        if (supplier == null) return BigDecimal.ZERO;
        return journalLineRepo.findDebitBalanceByAccountId(supplier.getId())
                .max(BigDecimal.ZERO)
                .setScale(2, java.math.RoundingMode.HALF_UP);
    }

    @Transactional(readOnly = true)
    public BigDecimal getAvailableSupplierCredit(String supplierName) {
        return availableSupplierCredit(supplierName, false);
    }

    private void preparePurchaseSettlement(Purchase purchase, boolean applyAvailableCredit) {
        BigDecimal total = purchase.getGrandTotal() == null
                ? BigDecimal.ZERO : purchase.getGrandTotal();
        BigDecimal cashPaid = purchase.getCashPaid() == null
                ? BigDecimal.ZERO : purchase.getCashPaid();
        if (cashPaid.signum() < 0 || cashPaid.compareTo(total) > 0) {
            throw new IllegalArgumentException("Cash paid cannot exceed the purchase total");
        }
        BigDecimal availableCredit = applyAvailableCredit
                ? availableSupplierCredit(purchase.getSupplierName(), true)
                : BigDecimal.ZERO;
        BigDecimal appliedCredit = availableCredit.min(total.subtract(cashPaid))
                .max(BigDecimal.ZERO)
                .setScale(2, java.math.RoundingMode.HALF_UP);
        if (applyAvailableCredit) {
            purchase.setCreditAppliedAmount(appliedCredit);
        }
    }



    private void validateOpenAccountingPeriod(java.time.LocalDate date) {

        if (date == null) {

            throw new IllegalArgumentException("Purchase date is required");

        }

        FinancialYear financialYear = financialYearRepo

                .findFirstByStartDateLessThanEqualAndEndDateGreaterThanEqual(date, date)

                .orElseThrow(() -> new IllegalArgumentException(

                        "No financial year exists for purchase date: " + date));

        if (financialYear.isClosed()) {

            throw new IllegalStateException(

                    "Financial year " + financialYear.getName() + " is closed");

        }

        AccountingPeriod accountingPeriod = accountingPeriodRepo

                .findFirstByFinancialYear_IdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(

                        financialYear.getId(), date, date)

                .orElseThrow(() -> new IllegalArgumentException(

                        "No accounting period exists for purchase date: " + date));

        if (accountingPeriod.isClosed()) {

            throw new IllegalStateException(

                    "Accounting period " + accountingPeriod.getName() + " is closed");

        }

    }



    // =========================================================

    // CALCULATE PURCHASE TOTAL

    // =========================================================



    private BigDecimal calculatePurchaseTotal(Purchase purchase) {



        if (purchase == null

                || purchase.getItems() == null

                || purchase.getItems().isEmpty()) {



            return BigDecimal.ZERO;

        }



        return purchase.getItems()

                .stream()

                .filter(item -> item != null)

                .map(PurchaseItem::getTotal)

                .filter(total -> total != null)

                .reduce(BigDecimal.ZERO, BigDecimal::add);

    }





    // =========================================================

    // CREATE JOURNAL ENTRY

    // =========================================================



    private JournalEntry createPurchaseJournal(

            Purchase purchase,

            BigDecimal amount) {



        if (purchase == null) {

            throw new RuntimeException("Purchase cannot be null");

        }

        if (amount == null) {

            amount = BigDecimal.ZERO;

        }



        if (amount.compareTo(BigDecimal.ZERO) < 0) {

            throw new RuntimeException(

                    "Purchase amount cannot be negative");

        }





        // =====================================================

        // FIND PURCHASE ACCOUNT

        // =====================================================



        Account purchaseAcc =

                findAccountByName("Purchases");



        if (purchaseAcc == null) {

            throw new RuntimeException(

                    "Purchases account not found");

        }





        // =====================================================

        // FIND SUPPLIER

        // =====================================================



        Account supplier =

                findAccountByName(

                        purchase.getSupplierName());





        // =====================================================

        // FIND CASH ACCOUNT

        // =====================================================



        Account cash =

                findAccountByName("Cash");





        // =====================================================

        // CREATE JOURNAL

        // =====================================================



        JournalEntry journal = journalRepo.findFirstByVoucherNumber(purchase.getVoucherNumber()).orElseGet(JournalEntry::new);
        journal.setVoucherType("PURCHASE");





        // Voucher number

        journal.setVoucherNumber(

                purchase.getVoucherNumber());





        // Entry date

        journal.setEntryDate(purchase.getDate());

        FinancialYear financialYear = financialYearRepo

                .findFirstByStartDateLessThanEqualAndEndDateGreaterThanEqual(

                        purchase.getDate(), purchase.getDate())

                .orElseThrow(() -> new IllegalArgumentException(

                        "No financial year exists for purchase date: " + purchase.getDate()));

        journal.setFinancialYear(financialYear);

        accountingPeriodRepo

                .findFirstByFinancialYear_IdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(

                        financialYear.getId(), purchase.getDate(), purchase.getDate())

                .ifPresent(journal::setAccountingPeriod);





        // Description

        journal.setDescription(
                purchase.getDescription() == null || purchase.getDescription().isBlank()
                        ? "Purchase Entry - " + purchase.getSupplierName()
                        : purchase.getDescription().trim());





        // =====================================================

        // JOURNAL LINES

        // =====================================================



        List<JournalEntryLine> lines =

                new ArrayList<>();





        // =====================================================

        // PURCHASES A/C - DEBIT

        // =====================================================



        JournalEntryLine dr =

                new JournalEntryLine();



        dr.setAccount(purchaseAcc);



        boolean gstEnabledForPurchase = purchase.getGstTaxableAmount() != null

                && (purchase.getGstTaxableAmount().signum() > 0

                        || purchase.getGstTotal() != null && purchase.getGstTotal().signum() > 0);

        dr.setDebit(gstEnabledForPurchase
                ? gstBalancedTaxable(purchase.getGrandTotal(), purchase.getGstTaxableAmount(), purchase.getGstCgst(), purchase.getGstSgst(), purchase.getGstIgst(), purchase.getGstCess())
                : amount);



        dr.setCredit(BigDecimal.ZERO);



        dr.setJournalEntry(journal);



        lines.add(dr);



        if (gstEnabledForPurchase) {
            BigDecimal[] intraState = splitIntraState(purchase.getGstCgst(), purchase.getGstSgst(), purchase.getGstIgst());
            addInputTaxDebit(lines, journal, "Input CGST", intraState[0]);

            addInputTaxDebit(lines, journal, "Input SGST", intraState[1]);

            addInputTaxDebit(lines, journal, "Input IGST", purchase.getGstIgst());

            addInputTaxDebit(lines, journal, "Input GST Cess", purchase.getGstCess());

            amount = purchase.getGrandTotal();

        }





        // =====================================================

        // SUPPLIER / CASH - CREDIT

        // =====================================================



        JournalEntryLine cr =

                new JournalEntryLine();





        if (supplier != null) {



            // Credit Supplier

            cr.setAccount(supplier);



        } else {



            // If supplier account is not found,

            // use Cash account.



            if (cash == null) {

                throw new RuntimeException(

                        "Cash account not found");

            }



            cr.setAccount(cash);

        }





        BigDecimal paid = purchase.getCashPaid() == null ? BigDecimal.ZERO : purchase.getCashPaid();
        BigDecimal balance = amount.subtract(paid).max(BigDecimal.ZERO);
        if (paid.signum() > 0) {
            if (cash == null) {
                throw new RuntimeException("Cash account not found");
            }
            JournalEntryLine cashLine = new JournalEntryLine();
            cashLine.setAccount(cash);
            cashLine.setDebit(BigDecimal.ZERO);
            cashLine.setCredit(paid);
            cashLine.setJournalEntry(journal);
            lines.add(cashLine);
        }
        if (balance.signum() > 0 || paid.signum() == 0) {
            cr.setDebit(BigDecimal.ZERO);
            cr.setCredit(balance);
            cr.setJournalEntry(journal);
            lines.add(cr);
        }





        // =====================================================

        // SET LINES

        // =====================================================



        journal.getLines().clear();
        journal.getLines().addAll(lines);





        // =====================================================

        // SAVE JOURNAL

        // =====================================================



        return journalRepo.save(journal);

    }



    private static BigDecimal n(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static BigDecimal[] splitIntraState(BigDecimal cgst, BigDecimal sgst, BigDecimal igst) {
        if (n(igst).signum() != 0) return new BigDecimal[]{n(cgst), n(sgst)};
        return GSTCalculationService.splitIntraStateTax(n(cgst).add(n(sgst)));
    }

    private static BigDecimal gstBalancedTaxable(BigDecimal gross, BigDecimal taxable, BigDecimal cgst, BigDecimal sgst,
                                                  BigDecimal igst, BigDecimal cess) {
        if (n(taxable).signum() > 0) {
            return n(taxable).setScale(2, java.math.RoundingMode.HALF_UP);
        }
        BigDecimal[] intraState = splitIntraState(cgst, sgst, igst);
        return n(gross).subtract(intraState[0]).subtract(intraState[1])
                .subtract(n(igst)).subtract(n(cess)).setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private void addInputTaxDebit(List<JournalEntryLine> lines, JournalEntry journal,

            String accountName, BigDecimal value) {

        BigDecimal amount = value == null ? BigDecimal.ZERO : value;

        if (amount.signum() <= 0) return;

        Account inputTaxAccount = findAccountByName(accountName);

        if (inputTaxAccount == null) {

            inputTaxAccount = new Account();

            inputTaxAccount.setName(accountName);

            inputTaxAccount.setType(AccountType.ASSET);

            inputTaxAccount.setAccountGroup("CURRENT_ASSETS");

            inputTaxAccount.setBalance(BigDecimal.ZERO);

            inputTaxAccount = accountRepo.save(inputTaxAccount);

        }

        JournalEntryLine line = new JournalEntryLine();

        line.setAccount(inputTaxAccount);

        line.setDebit(amount);

        line.setCredit(BigDecimal.ZERO);

        line.setJournalEntry(journal);

        lines.add(line);

    }





    // =========================================================

    // DELETE JOURNAL

    // =========================================================



    private void deleteJournalByDescription(String desc) {



        if (desc == null || desc.isBlank()) {

            return;

        }



        List<JournalEntry> entries =

                journalRepo.findAll();





        for (JournalEntry journal : entries) {



            if (journal.getDescription() != null

                    && journal.getDescription()

                            .contains(desc)) {



                journalRepo.delete(journal);

            }

        }

    }



        private void deleteJournalByVoucherNumber(String voucherNumber) {

                if (voucherNumber == null || voucherNumber.isBlank()) {

                        return;

                }



                journalRepo.deleteByVoucherNumber(voucherNumber);

                journalRepo.flush();

        }





    // =========================================================

    // SAVE PURCHASE

    // =========================================================



    @Transactional

    public Purchase savePurchase(Purchase purchase) {
        populateRegisteredPhone(purchase);



        if (purchase == null) {

            throw new RuntimeException(

                    "Purchase cannot be null");

        }

        inventoryLedgerService.initialize();



                if (purchase.getSupplierName() == null || purchase.getSupplierName().isBlank()) {

                        throw new IllegalArgumentException("Supplier is required");

                }



                // if (purchase.getDate() == null || purchase.getDate().isBlank()) {

                //         throw new IllegalArgumentException("Purchase date is required");

                // }



                if (purchase.getDate() == null ) {

                        throw new IllegalArgumentException("Purchase date is required");

                }



                Long tenantId = TenantContext.require();

                int year = purchase.getDate().getYear();

                purchase.setVoucherNumber(null);

                validateOpenAccountingPeriod(purchase.getDate());





        // =====================================================

        // VALIDATE ITEMS

        // =====================================================



        if (purchase.getItems() == null

                || purchase.getItems().isEmpty()) {



            throw new RuntimeException(

                    "Purchase must contain at least one item");

        }





        // =====================================================

        // CALCULATE TOTAL

        // =====================================================



        BigDecimal totalAmount =

                calculatePurchaseTotal(purchase);

        BigDecimal cashPaid = purchase.getCashPaid() == null ? BigDecimal.ZERO : purchase.getCashPaid();
        if (cashPaid.signum() < 0) {
            throw new IllegalArgumentException("Cash paid cannot be negative");
        }
        purchase.setCashPaid(cashPaid);





        // =====================================================

        // STOCK UPDATE

        // =====================================================



        for (PurchaseItem item :

                purchase.getItems()) {



            if (item == null) {

                continue;

            }





            if (item.getProduct() == null) {

                throw new RuntimeException(

                        "Product is required for purchase item");

            }





            Long productId =

                    item.getProduct().getId();





            if (productId == null) {

                throw new RuntimeException(

                        "Product ID is required");

            }





            if (item.getQuantity() < 0) {

                throw new RuntimeException(

                        "Quantity cannot be negative");

            }





            // =================================================

            // FIND PRODUCT

            // =================================================



            Product product =

                    productRepo.findById(productId)

                            .orElseThrow(() ->

                                    new RuntimeException(

                                            "Product not found with ID: "

                                                    + productId));





            // =================================================

            // GET CURRENT STOCK

            // =================================================



            BigDecimal currentStock =

                    product.getCurrentStockQuantity();



            if (currentStock == null) {

                currentStock =

                        BigDecimal.ZERO;

            }





            // =================================================

            // ADD PURCHASE QUANTITY

            // =================================================



            BigDecimal quantity =

                    BigDecimal.valueOf(

                            item.getQuantity());





                    product.setCurrentStockQuantity(

                    currentStock.add(quantity)

            );





            // =================================================

            // SAVE PRODUCT

            // =================================================



            productRepo.save(product);





            // =================================================

            // SET RELATIONSHIPS

            // =================================================



            item.setProduct(product);



            item.setPurchase(purchase);

        }





        // =====================================================

        // SAVE PURCHASE

        // =====================================================



        Purchase savedPurchase = purchaseRepo.saveAndFlush(purchase);

        savedPurchase.setVoucherNumber(String.format(

                "PURV-%d-%d-%06d", tenantId, year, savedPurchase.getId()));

        savedPurchase = purchaseRepo.saveAndFlush(savedPurchase);

        taxApiService.syncPurchaseTax(savedPurchase);

        savedPurchase = purchaseRepo.saveAndFlush(savedPurchase);

        preparePurchaseSettlement(savedPurchase,
                savedPurchase.isApplyAvailableSupplierCredit());
        savedPurchase = purchaseRepo.saveAndFlush(savedPurchase);

        createPurchaseJournal(savedPurchase, totalAmount);
        postPurchaseLedgerMovements(
                savedPurchase.getItems(), savedPurchase.getVoucherNumber(), true);

        return savedPurchase;

    }





    // =========================================================

    // ASYNC SAVE

    // =========================================================



    @Async("accountExecutor")

    public CompletableFuture<Purchase> savePurchaseAsync(

            Purchase purchase) {



        return CompletableFuture.completedFuture(

                transactionTemplate.execute(status -> savePurchase(purchase)));

    }





    // =========================================================

    // ASYNC GET ALL

    // =========================================================



    @Async("accountExecutor")

    public CompletableFuture<List<Purchase>> getAllAsync() {



        return CompletableFuture.completedFuture(

                getAll());

    }





    // =========================================================

    // ASYNC GET BY ID

    // =========================================================



    @Async("accountExecutor")

    public CompletableFuture<Purchase> getByIdAsync(

            @NonNull Long id) {



        return CompletableFuture.completedFuture(

                getById(id));

    }





    // =========================================================

    // ASYNC UPDATE

    // =========================================================



    @Async("accountExecutor")

    public CompletableFuture<Purchase> updatePurchaseAsync(

            @NonNull Long id,

            Purchase newPurchase) {



        return CompletableFuture.completedFuture(

                transactionTemplate.execute(status -> updatePurchase(id, newPurchase)));

    }





    // =========================================================

    // ASYNC DELETE

    // =========================================================



    @Async("accountExecutor")

    @Transactional

    public CompletableFuture<String> deleteAsync(

            @NonNull Long id) {



        return CompletableFuture.completedFuture(

                delete(id));

    }





    // =========================================================

    // GET ALL

    // =========================================================



    public List<Purchase> getAll() {



        return purchaseRepo.findAll();

    }





    // =========================================================

    // GET BY ID

    // =========================================================



    public Purchase getById(

            @NonNull Long id) {



        return purchaseRepo.findById(id)

                .orElseThrow(() ->

                        new RuntimeException(

                                "Purchase not found with ID: "

                                        + id));

    }





    // =========================================================

    // UPDATE PURCHASE

    // =========================================================



    @Transactional

    public Purchase updatePurchase(

            @NonNull Long id,

            Purchase newPurchase) {
        populateRegisteredPhone(newPurchase);



        if (newPurchase == null) {

            throw new RuntimeException(

                    "Updated purchase cannot be null");

        }





        // =====================================================

        // GET EXISTING PURCHASE

        // =====================================================



        Purchase existing = purchaseRepo.findForSettlement(id).orElseThrow(() -> new IllegalArgumentException("Purchase not found"));
        inventoryLedgerService.initialize();
        List<PurchaseItem> oldItems = new ArrayList<>(existing.getItems());
        ensureInvoiceOpen(existing.getVoucherNumber());
        if (existing.getSettledAmount() != null && existing.getSettledAmount().signum() > 0
                && !java.util.Objects.equals(existing.getSupplierName(), newPurchase.getSupplierName())) {
            throw new IllegalArgumentException("Remove bill allocations before changing the supplier");
        }






        // =====================================================

        // VALIDATE NEW ITEMS

        // =====================================================



        if (newPurchase.getItems() == null

                || newPurchase.getItems().isEmpty()) {



            throw new RuntimeException(

                    "Purchase must contain at least one item");

        }

        validateOpenAccountingPeriod(newPurchase.getDate());





        // =====================================================

        // REVERSE OLD STOCK

        // =====================================================



        if (existing.getItems() != null) {



            for (PurchaseItem oldItem :

                    existing.getItems()) {



                if (oldItem == null) {

                    continue;

                }





                Product product =

                        oldItem.getProduct();





                if (product == null) {

                    continue;

                }





                // =============================================

                // CURRENT STOCK

                // =============================================



                BigDecimal currentStock =

                        product.getCurrentStockQuantity();



                if (currentStock == null) {

                    currentStock =

                            BigDecimal.ZERO;

                }





                // =============================================

                // OLD QUANTITY

                // =============================================



                BigDecimal oldQuantity =

                        BigDecimal.valueOf(

                                oldItem.getQuantity());





                // =============================================

                // REVERSE OLD PURCHASE

                // =============================================



                BigDecimal newStock =

                        currentStock.subtract(

                                oldQuantity);





                // =============================================

                // PREVENT NEGATIVE STOCK

                // =============================================



                if (newStock.compareTo(

                        BigDecimal.ZERO) < 0) {



                    throw new RuntimeException(

                            "Stock cannot become negative "

                                    + "while updating purchase. "

                                    + "Product: "

                                    + product.getName());

                }





                product.setCurrentStockQuantity(

                        newStock);





                productRepo.save(product);

            }

        }





        // =====================================================

        // DELETE OLD JOURNAL

        // =====================================================



        





        // =====================================================

        // CALCULATE NEW TOTAL

        // =====================================================



        BigDecimal newAmount =

                calculatePurchaseTotal(

                        newPurchase);

        BigDecimal cashPaid = newPurchase.getCashPaid() == null
                ? (existing.getCashPaid() == null ? BigDecimal.ZERO : existing.getCashPaid())
                : newPurchase.getCashPaid();
        if (cashPaid.signum() < 0) {
            throw new IllegalArgumentException("Cash paid cannot be negative");
        }

        newPurchase.setVoucherNumber(existing.getVoucherNumber());





        // =====================================================

        // APPLY NEW STOCK

        // =====================================================



        for (PurchaseItem item :

                newPurchase.getItems()) {



            if (item == null) {

                continue;

            }





            if (item.getProduct() == null) {

                throw new RuntimeException(

                        "Product is required for purchase item");

            }





            Long productId =

                    item.getProduct().getId();





            if (productId == null) {

                throw new RuntimeException(

                        "Product ID is required");

            }





            if (item.getQuantity() < 0) {

                throw new RuntimeException(

                        "Quantity cannot be negative");

            }





            // =================================================

            // FIND PRODUCT

            // =================================================



            Product product =

                    productRepo.findById(productId)

                            .orElseThrow(() ->

                                    new RuntimeException(

                                            "Product not found with ID: "

                                                    + productId));





            // =================================================

            // CURRENT STOCK

            // =================================================



            BigDecimal currentStock =

                    product.getCurrentStockQuantity();



            if (currentStock == null) {

                currentStock =

                        BigDecimal.ZERO;

            }





            // =================================================

            // NEW QUANTITY

            // =================================================



            BigDecimal quantity =

                    BigDecimal.valueOf(

                            item.getQuantity());





            // =================================================

            // ADD NEW PURCHASE QUANTITY

            // =================================================



            product.setCurrentStockQuantity(

                    currentStock.add(quantity)

            );





            // =================================================

            // SAVE PRODUCT

            // =================================================



            productRepo.save(product);





            // =================================================

            // SET RELATIONSHIPS

            // =================================================



            item.setProduct(product);



            item.setPurchase(existing);

        }





        // =====================================================

        // CREATE NEW JOURNAL

        // =====================================================



        // =====================================================

        // UPDATE PURCHASE FIELDS

        // =====================================================



        existing.getItems().clear();
        existing.getItems().addAll(newPurchase.getItems());





        existing.setDate(

                newPurchase.getDate());





        if(newPurchase.getGstRegistrationId()!=null) existing.setGstRegistrationId(newPurchase.getGstRegistrationId());
        existing.setSupplierInvoiceNumber(newPurchase.getSupplierInvoiceNumber());
        existing.setSupplierName(

                newPurchase.getSupplierName());





        existing.setPhoneNo(

                newPurchase.getPhoneNo());

        existing.setCashPaid(cashPaid);
        existing.setCreditAppliedAmount(
                existing.getCreditAppliedAmount() == null
                        ? BigDecimal.ZERO : existing.getCreditAppliedAmount());





        existing.setVoucherNumber(

                newPurchase.getVoucherNumber());





        // =====================================================

        // SAVE UPDATED PURCHASE

        // =====================================================



        Purchase updatedPurchase = purchaseRepo.save(existing);

        taxApiService.syncPurchaseTax(updatedPurchase);
        if (cashPaid
                .add(existing.getSettledAmount() == null ? BigDecimal.ZERO : existing.getSettledAmount())
                .add(existing.getCreditAppliedAmount() == null ? BigDecimal.ZERO : existing.getCreditAppliedAmount())
                .compareTo(updatedPurchase.getGrandTotal()) > 0) {
            throw new IllegalArgumentException("Invoice total cannot be less than its allocated payments");
        }

        updatedPurchase = purchaseRepo.save(updatedPurchase);

        if (cashPaid.compareTo(updatedPurchase.getGrandTotal()) > 0) {
            throw new IllegalArgumentException("Cash paid cannot exceed the purchase total");
        }

        createPurchaseJournal(

                updatedPurchase,

                updatedPurchase.getGrandTotal() == null

                        ? newAmount : updatedPurchase.getGrandTotal());

        postPurchaseLedgerMovements(oldItems, updatedPurchase.getVoucherNumber(), false);
        postPurchaseLedgerMovements(updatedPurchase.getItems(), updatedPurchase.getVoucherNumber(), true);
        return updatedPurchase;

    }





    // =========================================================

    // DELETE PURCHASE

    // =========================================================



    @Transactional
    public String delete(@NonNull Long id) {
        Purchase purchase = purchaseRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Purchase not found with ID: " + id));
        inventoryLedgerService.initialize();
        List<PurchaseItem> deletedItems = purchase.getItems() == null
                ? List.of() : new ArrayList<>(purchase.getItems());

        // Preserve product IDs before deleting purchase items.
        if (purchase.getSettledAmount() != null && purchase.getSettledAmount().signum() > 0) {
            throw new IllegalArgumentException("Remove settlement voucher allocations before deleting this bill");
        }
        List<Long> affectedProductIds = new ArrayList<>();

        if (purchase.getItems() != null) {
            for (PurchaseItem item : purchase.getItems()) {
                if (item == null || item.getProduct() == null) {
                    continue;
                }

                Long productId = item.getProduct().getId();
                if (productId != null && !affectedProductIds.contains(productId)) {
                    affectedProductIds.add(productId);
                }
            }
        }

        // Delete the journal entry linked to this purchase voucher.
        deleteJournalByVoucherNumber(purchase.getVoucherNumber());

        // Cancel the associated tax invoice, when applicable.
        taxApiService.cancelSourceInvoice("PURCHASE", purchase.getId());

        // Delete the purchase (and its items according to the entity mapping).
        purchaseRepo.delete(purchase);
        purchaseRepo.flush();

        // Recalculate stock for affected products after deletion.
        for (Long productId : affectedProductIds) {
            productService.recalculateCurrentStockQuantity(productId);
        }
        postPurchaseLedgerMovements(deletedItems, purchase.getVoucherNumber(), false);

        return "Purchase and linked journal entry deleted successfully";
    }

    private void postPurchaseLedgerMovements(
            List<PurchaseItem> items, String voucherNumber, boolean inbound) {
        if (items == null) return;
        for (PurchaseItem item : items) {
            if (item == null || item.getProduct() == null || item.getProduct().getId() == null) continue;
            inventoryLedgerService.postExistingTransactionMovement(
                    item.getProduct().getId(),
                    BigDecimal.valueOf(item.getQuantity()),
                    item.getPrice(),
                    inbound,
                    inbound ? InventoryVoucherType.PURCHASE : InventoryVoucherType.RETURN_OUT,
                    voucherNumber == null ? "PURCHASE-" + item.getProduct().getId() : voucherNumber,
                    inbound ? "Purchase stock receipt" : "Purchase reversal");
        }
    }


@Transactional
public boolean deleteByVoucherNumber(String voucherNumber) {

    if (voucherNumber == null || voucherNumber.isBlank()) {
        return false;
    }

    Purchase purchase = purchaseRepo
            .findFirstByVoucherNumber(voucherNumber)
            .orElse(null);

    if (purchase == null) {
        return false;
    }

    // Reuse the existing deletion logic.
    delete(purchase.getId());

    return true;
}







}
