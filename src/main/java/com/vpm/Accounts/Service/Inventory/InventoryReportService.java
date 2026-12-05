// package com.vpm.Accounts.Service.Inventory;

// import com.vpm.Accounts.DTO.Inventory.InventoryReportResponse;
// import com.vpm.Accounts.Entity.Product;
// import com.vpm.Accounts.Entity.Sale;
// import com.vpm.Accounts.Entity.SaleItem;
// import com.vpm.Accounts.Entity.Purchase;
// import com.vpm.Accounts.Entity.PurchaseItem;
// import com.vpm.Accounts.Repository.ProductRepository;
// import com.vpm.Accounts.Repository.SaleRepository;
// import com.vpm.Accounts.Repository.PurchaseRepository;

// import org.springframework.stereotype.Service;
// import org.springframework.transaction.annotation.Transactional;

// import java.math.BigDecimal;
// import java.math.RoundingMode;
// import java.time.LocalDate;
// import java.util.*;
// import java.util.stream.Collectors;

// @Service
// @Transactional(readOnly = true)
// public class InventoryReportService {

//     private static final BigDecimal ZERO = BigDecimal.ZERO;
//     private static final int SCALE = 2;

//     private final ProductRepository productRepository;
//     private final SaleRepository saleRepository;
//     private final PurchaseRepository purchaseRepository;

//     public InventoryReportService(
//             ProductRepository productRepository,
//             SaleRepository saleRepository,
//             PurchaseRepository purchaseRepository) {

//         this.productRepository = productRepository;
//         this.saleRepository = saleRepository;
//         this.purchaseRepository = purchaseRepository;
//     }

//     private BigDecimal n(BigDecimal value) {
//         return value == null ? ZERO : value;
//     }

//     private BigDecimal money(BigDecimal value) {
//         return n(value).setScale(SCALE, RoundingMode.HALF_UP);
//     }

//     private BigDecimal quantity(Product product) {
//         return product.getCurrentStockQuantity() == null
//                 ? ZERO
//                 : product.getCurrentStockQuantity();
//     }

//     private String category(Product product) {
//         return product.getCategory() == null
//                 || product.getCategory().isBlank()
//                 ? "Uncategorized"
//                 : product.getCategory();
//     }

//     private String unitLabel(Product product) {
//         if (product.getUnits() == null) return "";
//         String name = product.getUnits().getUnitName();
//         String symbol = product.getUnits().getUnitSymbol();
//         if (name == null || name.isBlank()) return symbol == null ? "" : symbol;
//         if (symbol == null || symbol.isBlank()) return name;
//         return name + " (" + symbol + ")";
//     }

//     private BigDecimal productCost(Product product) {
//         if (product.getCostPrice() != null
//                 && product.getCostPrice().signum() > 0) {
//             return product.getCostPrice();
//         }

//         if (product.getPurchasePrice() != null
//                 && product.getPurchasePrice().signum() >= 0) {
//             return product.getPurchasePrice();
//         }

//         return ZERO;
//     }

//     private boolean inRange(
//             LocalDate date,
//             LocalDate from,
//             LocalDate to) {

//         if (date == null) return false;

//         return (from == null || !date.isBefore(from))
//                 && (to == null || !date.isAfter(to));
//     }

//     private InventoryReportResponse response(
//             String name,
//             LocalDate from,
//             LocalDate to,
//             List<Map<String, Object>> rows) {

//         InventoryReportResponse result = new InventoryReportResponse();

//         result.setReportName(name);
//         result.setFromDate(from == null ? null : from.toString());
//         result.setToDate(to == null ? null : to.toString());
//         result.setRows(rows);
//         result.setTotalItems(rows.size());

//         return result;
//     }

//     private Map<String, Object> row(Object... values) {
//         Map<String, Object> result = new LinkedHashMap<>();

//         for (int i = 0; i < values.length; i += 2) {
//             result.put(String.valueOf(values[i]), values[i + 1]);
//         }

//         return result;
//     }

//     private List<Product> products() {
//         return productRepository.findAll();
//     }

//     private List<Sale> sales(LocalDate from, LocalDate to) {
//         return saleRepository.findAll().stream()
//                 .filter(s -> inRange(s.getDate(), from, to))
//                 .toList();
//     }

//     private List<Purchase> purchases(LocalDate from, LocalDate to) {
//         return purchaseRepository.findAll().stream()
//                 .filter(p -> inRange(p.getDate(), from, to))
//                 .toList();
//     }

//     private BigDecimal saleLineGross(SaleItem item) {
//         return n(item.getPrice())
//                 .multiply(BigDecimal.valueOf(item.getQuantity()));
//     }

//     /*
//      * Allocate an invoice-level discount proportionally to each line.
//      * The final line receives the rounding residual so that the
//      * allocated discounts reconcile to the invoice discount.
//      */
//     private Map<Long, BigDecimal> allocatedDiscounts(Sale sale) {

//         Map<Long, BigDecimal> result = new HashMap<>();

//         List<SaleItem> items = sale.getItems() == null
//                 ? Collections.emptyList()
//                 : sale.getItems();

//         BigDecimal totalGross = items.stream()
//                 .map(this::saleLineGross)
//                 .reduce(ZERO, BigDecimal::add);

//         BigDecimal discount = n(sale.getDiscountAmount())
//                 .max(ZERO)
//                 .min(totalGross);

//         if (items.isEmpty() || totalGross.signum() <= 0) {
//             return result;
//         }

//         BigDecimal allocated = ZERO;

//         for (int i = 0; i < items.size(); i++) {

//             SaleItem item = items.get(i);
//             BigDecimal lineGross = saleLineGross(item);
//             BigDecimal lineDiscount;

//             if (i == items.size() - 1) {
//                 lineDiscount = discount.subtract(allocated);
//             } else {
//                 lineDiscount = discount
//                         .multiply(lineGross)
//                         .divide(totalGross, 2, RoundingMode.HALF_UP);

//                 allocated = allocated.add(lineDiscount);
//             }

//             result.put(
//                     item.getId(),
//                     lineDiscount.max(ZERO)
//             );
//         }

//         return result;
//     }

//     private BigDecimal lineDiscount(
//             Sale sale,
//             SaleItem item) {

//         return allocatedDiscounts(sale)
//                 .getOrDefault(item.getId(), ZERO);
//     }

//     private BigDecimal saleLineNet(
//             Sale sale,
//             SaleItem item) {

//         return saleLineGross(item)
//                 .subtract(lineDiscount(sale, item))
//                 .max(ZERO);
//     }

//     private BigDecimal saleLineCost(SaleItem item) {

//         if (item.getCostPriceAtSale() != null) {
//             return item.getCostPriceAtSale()
//                     .multiply(BigDecimal.valueOf(item.getQuantity()));
//         }

//         Product product = item.getProduct();

//         if (product == null) return ZERO;

//         // Fallback for older sale lines without a saved cost snapshot.
//         return productCost(product)
//                 .multiply(BigDecimal.valueOf(item.getQuantity()));
//     }

//     // ---------------------------------------------------------
//     // 1. STOCK SUMMARY
//     // ---------------------------------------------------------

//     public InventoryReportResponse stockSummary() {

//         List<Map<String, Object>> rows = new ArrayList<>();

//         BigDecimal totalQty = ZERO;
//         BigDecimal totalValue = ZERO;

//         for (Product product : products()) {

//             BigDecimal qty = quantity(product);
//             BigDecimal cost = productCost(product);
//             BigDecimal value = qty.multiply(cost);

//             totalQty = totalQty.add(qty);
//             totalValue = totalValue.add(value);

//             rows.add(row(
//                     "productId", product.getId(),
//                     "productName", product.getName(),
//                     "productCode", product.getCode(),
//                     "category", category(product),
//                     "quantity", qty,
//                     "unit", unitLabel(product),
//                     "purchasePrice", money(product.getPurchasePrice()),
//                     "sellingPrice", money(product.getSellingPrice()),
//                     "unitCost", money(cost),
//                     "stockValue", money(value)
//             ));
//         }

//         InventoryReportResponse result =
//                 response("Stock Summary", null, null, rows);

//         result.setTotalQuantity(totalQty);
//         result.setTotalStockValue(money(totalValue));

//         return result;
//     }

//     // ---------------------------------------------------------
//     // 2. STOCK DETAILS
//     // ---------------------------------------------------------

//     public InventoryReportResponse stockDetails() {

//         List<Map<String, Object>> rows = new ArrayList<>();

//         for (Product product : products()) {

//             BigDecimal qty = quantity(product);
//             BigDecimal cost = productCost(product);

//             rows.add(row(
//                     "productId", product.getId(),
//                     "productName", product.getName(),
//                     "productCode", product.getCode(),
//                     "category", category(product),
//                     "openingQuantity", n(product.getOpeningStockQuantity()),
//                     "currentQuantity", qty,
//                     "reorderLevel", n(product.getReorderLevel()),
//                     "purchasePrice", money(product.getPurchasePrice()),
//                     "sellingPrice", money(product.getSellingPrice()),
//                     "unitCost", money(cost),
//                     "stockValue", money(qty.multiply(cost)),
//                     "unit", product.getUnits() == null
//                             ? ""
//                             : product.getUnits().getUnitName()
//             ));
//         }

//         return response("Stock Details", null, null, rows);
//     }

//     // ---------------------------------------------------------
//     // 3. ITEM DETAILS
//     // ---------------------------------------------------------

//     public InventoryReportResponse itemDetails(Long productId) {

//         Product product = productRepository.findById(productId)
//                 .orElseThrow(() ->
//                         new IllegalArgumentException("Product not found: " + productId));

//         List<Map<String, Object>> rows = new ArrayList<>();

//         rows.add(row(
//                 "productId", product.getId(),
//                 "productName", product.getName(),
//                 "productCode", product.getCode(),
//                 "category", category(product),
//                 "barcode", product.getBarcode(),
//                 "hsnSacCode", product.getHsnSacCode(),
//                 "gstRate", product.getGstRate(),
//                 "cessRate", product.getCessRate(),
//                 "purchasePrice", money(product.getPurchasePrice()),
//                 "sellingPrice", money(product.getSellingPrice()),
//                 "costPrice", money(productCost(product)),
//                 "openingQuantity", n(product.getOpeningStockQuantity()),
//                 "currentQuantity", quantity(product),
//                 "reorderLevel", n(product.getReorderLevel()),
//                 "unit", unitLabel(product),
//                 "stockValue", money(quantity(product).multiply(productCost(product)))
//         ));

//         return response("Item Details", null, null, rows);
//     }

//     // ---------------------------------------------------------
//     // 4. LOW STOCK SUMMARY
//     // ---------------------------------------------------------

//     public InventoryReportResponse lowStock() {

//         List<Map<String, Object>> rows = new ArrayList<>();

//         for (Product product : products()) {

//             BigDecimal reorder = n(product.getReorderLevel());
//             BigDecimal current = quantity(product);

//             // A zero reorder level means low-stock tracking is disabled.
//             if (reorder.signum() > 0 && current.compareTo(reorder) <= 0) {

//                 rows.add(row(
//                         "productId", product.getId(),
//                         "productName", product.getName(),
//                         "productCode", product.getCode(),
//                         "category", category(product),
//                         "currentQuantity", current,
//                         "reorderLevel", reorder,
//                         "unit", unitLabel(product),
//                         "shortageQuantity", reorder.subtract(current).max(ZERO)
//                 ));
//             }
//         }

//         return response("Low Stock Summary", null, null, rows);
//     }

//     // ---------------------------------------------------------
//     // 5. ITEM REPORT BY PARTY
//     // ---------------------------------------------------------

//     public InventoryReportResponse itemParty(
//             LocalDate from,
//             LocalDate to) {

//         Map<String, Map<String, Object>> grouped = new LinkedHashMap<>();

//         for (Sale sale : sales(from, to)) {

//             if (sale.getItems() == null) continue;

//             for (SaleItem item : sale.getItems()) {

//                 Product product = item.getProduct();
//                 if (product == null) continue;

//                 String key = "SALE|" + product.getId()
//                         + "|" + sale.getCustomerName();

//                 Map<String, Object> data = grouped.computeIfAbsent(
//                         key,
//                         k -> row(
//                                 "transactionType", "SALE",
//                                 "partyName", sale.getCustomerName(),
//                                 "productId", product.getId(),
//                                 "productName", product.getName(),
//                                 "quantity", ZERO,
//                                 "amount", ZERO
//                         )
//                 );

//                 data.put("quantity",
//                         ((BigDecimal) data.get("quantity"))
//                                 .add(BigDecimal.valueOf(item.getQuantity())));

//                 data.put("amount",
//                         ((BigDecimal) data.get("amount"))
//                                 .add(saleLineNet(sale, item)));
//             }
//         }

//         for (Purchase purchase : purchases(from, to)) {

//             if (purchase.getItems() == null) continue;

//             for (PurchaseItem item : purchase.getItems()) {

//                 Product product = item.getProduct();
//                 if (product == null) continue;

//                 String key = "PURCHASE|" + product.getId()
//                         + "|" + purchase.getSupplierName();

//                 Map<String, Object> data = grouped.computeIfAbsent(
//                         key,
//                         k -> row(
//                                 "transactionType", "PURCHASE",
//                                 "partyName", purchase.getSupplierName(),
//                                 "productId", product.getId(),
//                                 "productName", product.getName(),
//                                 "quantity", ZERO,
//                                 "amount", ZERO
//                         )
//                 );

//                 data.put("quantity",
//                         ((BigDecimal) data.get("quantity"))
//                                 .add(BigDecimal.valueOf(item.getQuantity())));

//                 data.put("amount",
//                         ((BigDecimal) data.get("amount"))
//                                 .add(n(item.getPrice())
//                                         .multiply(BigDecimal.valueOf(item.getQuantity()))));
//             }
//         }

//         return response(
//                 "Item Report By Party",
//                 from,
//                 to,
//                 new ArrayList<>(grouped.values())
//         );
//     }

//     // ---------------------------------------------------------
//     // 6. ITEM-WISE PROFIT AND LOSS
//     // ---------------------------------------------------------

//     public InventoryReportResponse itemProfitLoss(
//             LocalDate from,
//             LocalDate to) {

//         Map<Long, Map<String, Object>> grouped = new LinkedHashMap<>();

//         for (Sale sale : sales(from, to)) {

//             if (sale.getItems() == null) continue;

//             for (SaleItem item : sale.getItems()) {

//                 Product product = item.getProduct();
//                 if (product == null) continue;

//                 Map<String, Object> data = grouped.computeIfAbsent(
//                         product.getId(),
//                         k -> row(
//                                 "productId", product.getId(),
//                                 "productName", product.getName(),
//                                 "category", category(product),
//                                 "quantitySold", ZERO,
//                                 "grossSales", ZERO,
//                                 "discount", ZERO,
//                                 "netSales", ZERO,
//                                 "cost", ZERO,
//                                 "profit", ZERO
//                         )
//                 );

//                 BigDecimal qty = BigDecimal.valueOf(item.getQuantity());
//                 BigDecimal gross = saleLineGross(item);
//                 BigDecimal discount = lineDiscount(sale, item);
//                 BigDecimal net = gross.subtract(discount).max(ZERO);
//                 BigDecimal cost = saleLineCost(item);
//                 BigDecimal profit = net.subtract(cost);

//                 data.put("quantitySold",
//                         ((BigDecimal) data.get("quantitySold")).add(qty));

//                 data.put("grossSales",
//                         ((BigDecimal) data.get("grossSales")).add(gross));

//                 data.put("discount",
//                         ((BigDecimal) data.get("discount")).add(discount));

//                 data.put("netSales",
//                         ((BigDecimal) data.get("netSales")).add(net));

//                 data.put("cost",
//                         ((BigDecimal) data.get("cost")).add(cost));

//                 data.put("profit",
//                         ((BigDecimal) data.get("profit")).add(profit));
//             }
//         }

//         List<Map<String, Object>> rows =
//                 new ArrayList<>(grouped.values());

//         BigDecimal totalSales = ZERO;
//         BigDecimal totalDiscount = ZERO;
//         BigDecimal totalCost = ZERO;
//         BigDecimal totalProfit = ZERO;

//         for (Map<String, Object> data : rows) {
//             totalSales = totalSales.add((BigDecimal) data.get("netSales"));
//             totalDiscount = totalDiscount.add((BigDecimal) data.get("discount"));
//             totalCost = totalCost.add((BigDecimal) data.get("cost"));
//             totalProfit = totalProfit.add((BigDecimal) data.get("profit"));
//         }

//         InventoryReportResponse result =
//                 response("Item Wise Profit And Loss", from, to, rows);

//         result.setTotalSales(money(totalSales));
//         result.setTotalDiscount(money(totalDiscount));
//         result.setTotalCost(money(totalCost));
//         result.setTotalProfit(money(totalProfit));

//         return result;
//     }

//     // ---------------------------------------------------------
//     // 7. CATEGORY-WISE PROFIT AND LOSS
//     // ---------------------------------------------------------

//     public InventoryReportResponse categoryProfitLoss(
//             LocalDate from,
//             LocalDate to) {

//         Map<String, Map<String, Object>> grouped = new LinkedHashMap<>();

//         for (Sale sale : sales(from, to)) {

//             if (sale.getItems() == null) continue;

//             for (SaleItem item : sale.getItems()) {

//                 Product product = item.getProduct();
//                 if (product == null) continue;

//                 String category = category(product);

//                 Map<String, Object> data = grouped.computeIfAbsent(
//                         category,
//                         k -> row(
//                                 "category", category,
//                                 "quantitySold", ZERO,
//                                 "sales", ZERO,
//                                 "discount", ZERO,
//                                 "cost", ZERO,
//                                 "profit", ZERO
//                         )
//                 );

//                 BigDecimal net = saleLineNet(sale, item);
//                 BigDecimal discount = lineDiscount(sale, item);
//                 BigDecimal cost = saleLineCost(item);

//                 data.put("quantitySold",
//                         ((BigDecimal) data.get("quantitySold"))
//                                 .add(BigDecimal.valueOf(item.getQuantity())));

//                 data.put("sales",
//                         ((BigDecimal) data.get("sales")).add(net));

//                 data.put("discount",
//                         ((BigDecimal) data.get("discount")).add(discount));

//                 data.put("cost",
//                         ((BigDecimal) data.get("cost")).add(cost));

//                 data.put("profit",
//                         ((BigDecimal) data.get("profit"))
//                                 .add(net.subtract(cost)));
//             }
//         }

//         return response(
//                 "Category Wise Profit And Loss",
//                 from,
//                 to,
//                 new ArrayList<>(grouped.values())
//         );
//     }

//     // ---------------------------------------------------------
//     // 8. SALES BY ITEM CATEGORY
//     // ---------------------------------------------------------

//     public InventoryReportResponse salesByCategory(
//             LocalDate from,
//             LocalDate to) {

//         Map<String, Map<String, Object>> grouped = new LinkedHashMap<>();

//         for (Sale sale : sales(from, to)) {

//             if (sale.getItems() == null) continue;

//             for (SaleItem item : sale.getItems()) {

//                 Product product = item.getProduct();
//                 if (product == null) continue;

//                 String category = category(product);

//                 Map<String, Object> data = grouped.computeIfAbsent(
//                         category,
//                         k -> row(
//                                 "category", category,
//                                 "quantitySold", ZERO,
//                                 "grossSales", ZERO,
//                                 "discount", ZERO,
//                                 "netSales", ZERO
//                         )
//                 );

//                 data.put("quantitySold",
//                         ((BigDecimal) data.get("quantitySold"))
//                                 .add(BigDecimal.valueOf(item.getQuantity())));

//                 data.put("grossSales",
//                         ((BigDecimal) data.get("grossSales"))
//                                 .add(saleLineGross(item)));

//                 data.put("discount",
//                         ((BigDecimal) data.get("discount"))
//                                 .add(lineDiscount(sale, item)));

//                 data.put("netSales",
//                         ((BigDecimal) data.get("netSales"))
//                                 .add(saleLineNet(sale, item)));
//             }
//         }

//         return response(
//                 "Sales By Item Category",
//                 from,
//                 to,
//                 new ArrayList<>(grouped.values())
//         );
//     }

//     // ---------------------------------------------------------
//     // 9. PURCHASES BY ITEM CATEGORY
//     // ---------------------------------------------------------

//     public InventoryReportResponse purchasesByCategory(
//             LocalDate from,
//             LocalDate to) {

//         Map<String, Map<String, Object>> grouped = new LinkedHashMap<>();

//         for (Purchase purchase : purchases(from, to)) {

//             if (purchase.getItems() == null) continue;

//             for (PurchaseItem item : purchase.getItems()) {

//                 Product product = item.getProduct();
//                 if (product == null) continue;

//                 String category = category(product);

//                 Map<String, Object> data = grouped.computeIfAbsent(
//                         category,
//                         k -> row(
//                                 "category", category,
//                                 "quantityPurchased", ZERO,
//                                 "purchaseAmount", ZERO
//                         )
//                 );

//                 BigDecimal qty = BigDecimal.valueOf(item.getQuantity());
//                 BigDecimal amount = n(item.getPrice()).multiply(qty);

//                 data.put("quantityPurchased",
//                         ((BigDecimal) data.get("quantityPurchased")).add(qty));

//                 data.put("purchaseAmount",
//                         ((BigDecimal) data.get("purchaseAmount")).add(amount));
//             }
//         }

//         return response(
//                 "Purchases By Item Category",
//                 from,
//                 to,
//                 new ArrayList<>(grouped.values())
//         );
//     }

//     // ---------------------------------------------------------
//     // 10. STOCK SUMMARY BY ITEM CATEGORY
//     // ---------------------------------------------------------

//     public InventoryReportResponse stockByCategory() {

//         Map<String, Map<String, Object>> grouped = new LinkedHashMap<>();

//         for (Product product : products()) {

//             String category = category(product);

//             Map<String, Object> data = grouped.computeIfAbsent(
//                     category,
//                     k -> row(
//                             "category", category,
//                             "itemCount", 0,
//                             "quantity", ZERO,
//                             "stockValue", ZERO
//                     )
//             );

//             BigDecimal qty = quantity(product);
//             BigDecimal value = qty.multiply(productCost(product));

//             data.put("itemCount", (Integer) data.get("itemCount") + 1);
//             data.put("quantity",
//                     ((BigDecimal) data.get("quantity")).add(qty));
//             data.put("stockValue",
//                     ((BigDecimal) data.get("stockValue")).add(value));
//         }

//         return response(
//                 "Stock Summary By Item Category",
//                 null,
//                 null,
//                 new ArrayList<>(grouped.values())
//         );
//     }

//     // ---------------------------------------------------------
//     // 11. ITEM-WISE DISCOUNT
//     // ---------------------------------------------------------

//     public InventoryReportResponse itemDiscounts(
//             LocalDate from,
//             LocalDate to) {

//         Map<Long, Map<String, Object>> grouped = new LinkedHashMap<>();

//         for (Sale sale : sales(from, to)) {

//             if (sale.getItems() == null) continue;

//             for (SaleItem item : sale.getItems()) {

//                 Product product = item.getProduct();
//                 if (product == null) continue;

//                 Map<String, Object> data = grouped.computeIfAbsent(
//                         product.getId(),
//                         k -> row(
//                                 "productId", product.getId(),
//                                 "productName", product.getName(),
//                                 "category", category(product),
//                                 "quantitySold", ZERO,
//                                 "grossSales", ZERO,
//                                 "discount", ZERO,
//                                 "netSales", ZERO
//                         )
//                 );

//                 BigDecimal gross = saleLineGross(item);
//                 BigDecimal discount = lineDiscount(sale, item);

//                 data.put("quantitySold",
//                         ((BigDecimal) data.get("quantitySold"))
//                                 .add(BigDecimal.valueOf(item.getQuantity())));

//                 data.put("grossSales",
//                         ((BigDecimal) data.get("grossSales")).add(gross));

//                 data.put("discount",
//                         ((BigDecimal) data.get("discount")).add(discount));

//                 data.put("netSales",
//                         ((BigDecimal) data.get("netSales"))
//                                 .add(gross.subtract(discount).max(ZERO)));
//             }
//         }

//         List<Map<String, Object>> rows =
//                 new ArrayList<>(grouped.values());

//         BigDecimal totalDiscount = rows.stream()
//                 .map(r -> (BigDecimal) r.get("discount"))
//                 .reduce(ZERO, BigDecimal::add);

//         InventoryReportResponse result =
//                 response("Item Wise Discount", from, to, rows);

//         result.setTotalDiscount(money(totalDiscount));

//         return result;
//     }
// }

package com.vpm.Accounts.Service.Inventory;

import com.vpm.Accounts.DTO.Inventory.InventoryReportResponse;
import com.vpm.Accounts.Entity.*;
import com.vpm.Accounts.Repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

@Service
@Transactional(readOnly = true)
public class InventoryReportService {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final int SCALE = 2;

    private final ProductRepository productRepository;
    private final SaleRepository saleRepository;
    private final PurchaseRepository purchaseRepository;

    public InventoryReportService(
            ProductRepository productRepository,
            SaleRepository saleRepository,
            PurchaseRepository purchaseRepository) {
        this.productRepository = productRepository;
        this.saleRepository = saleRepository;
        this.purchaseRepository = purchaseRepository;
    }

    // Helper: Indian Financial Year (April 1 to March 31)
    public LocalDate[] resolveFinancialYear(LocalDate from, LocalDate to) {
        LocalDate anchor = from != null ? from : to != null ? to : LocalDate.now();
        int startYear = anchor.getMonthValue() >= 4 ? anchor.getYear() : anchor.getYear() - 1;
        LocalDate fyStart = LocalDate.of(startYear, 4, 1);
        LocalDate fyEnd = LocalDate.of(startYear + 1, 3, 31);
        return new LocalDate[]{
                from == null ? fyStart : from,
                to == null ? fyEnd : to
        };
    }

    private BigDecimal n(BigDecimal value) {
        return value == null ? ZERO : value;
    }

    private BigDecimal money(BigDecimal value) {
        return n(value).setScale(SCALE, RoundingMode.HALF_UP);
    }

    private BigDecimal quantity(Product product) {
        return product.getCurrentStockQuantity() == null ? ZERO : product.getCurrentStockQuantity();
    }

    private String category(Product product) {
        return (product.getCategory() == null || product.getCategory().isBlank())
                ? "Uncategorized" : product.getCategory();
    }

    private String unitLabel(Product product) {
        if (product.getUnits() == null) return "";
        String name = product.getUnits().getUnitName();
        String symbol = product.getUnits().getUnitSymbol();
        if (name == null || name.isBlank()) return symbol == null ? "" : symbol;
        if (symbol == null || symbol.isBlank()) return name;
        return name + " (" + symbol + ")";
    }

    private BigDecimal productCost(Product product) {
        if (product.getCostPrice() != null && product.getCostPrice().signum() > 0) {
            return product.getCostPrice();
        }
        if (product.getPurchasePrice() != null && product.getPurchasePrice().signum() >= 0) {
            return product.getPurchasePrice();
        }
        return ZERO;
    }

    private boolean inRange(LocalDate date, LocalDate from, LocalDate to) {
        if (from == null && to == null) return true;
        if (date == null) return false;
        return (from == null || !date.isBefore(from)) && (to == null || !date.isAfter(to));
    }

    private InventoryReportResponse response(
            String name, LocalDate from, LocalDate to, List<Map<String, Object>> rows) {
        InventoryReportResponse result = new InventoryReportResponse();
        result.setReportName(name);
        result.setFromDate(from == null ? null : from.toString());
        result.setToDate(to == null ? null : to.toString());
        result.setRows(rows);
        result.setTotalItems(rows.size());
        return result;
    }

    private Map<String, Object> row(Object... values) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i += 2) {
            result.put(String.valueOf(values[i]), values[i + 1]);
        }
        return result;
    }

    private List<Product> products() {
        return productRepository.findAll();
    }

    private List<Sale> sales(LocalDate from, LocalDate to) {
        return saleRepository.findAll().stream()
                .filter(s -> inRange(s.getDate(), from, to))
                .toList();
    }

    private List<Purchase> purchases(LocalDate from, LocalDate to) {
        return purchaseRepository.findAll().stream()
                .filter(p -> inRange(p.getDate(), from, to))
                .toList();
    }

    private BigDecimal saleQuantityBetween(
            List<Sale> transactions, Long productId, LocalDate from, LocalDate to) {
        BigDecimal quantity = ZERO;
        for (Sale sale : transactions) {
            LocalDate date = sale.getDate();
            if (date == null || (from != null && date.isBefore(from))
                    || (to != null && !date.isBefore(to)) || sale.getItems() == null) {
                continue;
            }
            for (SaleItem item : sale.getItems()) {
                if (item.getProduct() != null
                        && productId.equals(item.getProduct().getId())) {
                    quantity = quantity.add(BigDecimal.valueOf(item.getQuantity()));
                }
            }
        }
        return quantity;
    }

    private BigDecimal purchaseQuantityBetween(
            List<Purchase> transactions, Long productId, LocalDate from, LocalDate to) {
        BigDecimal quantity = ZERO;
        for (Purchase purchase : transactions) {
            LocalDate date = purchase.getDate();
            if (date == null || (from != null && date.isBefore(from))
                    || (to != null && !date.isBefore(to)) || purchase.getItems() == null) {
                continue;
            }
            for (PurchaseItem item : purchase.getItems()) {
                if (item.getProduct() != null
                        && productId.equals(item.getProduct().getId())) {
                    quantity = quantity.add(BigDecimal.valueOf(item.getQuantity()));
                }
            }
        }
        return quantity;
    }

    private BigDecimal saleLineGross(SaleItem item) {
        return n(item.getPrice()).multiply(BigDecimal.valueOf(item.getQuantity()));
    }

    // Index-based discount allocation prevents null-ID collisions
    private List<BigDecimal> allocatedDiscountsByIndex(Sale sale) {
        List<SaleItem> items = sale.getItems() == null ? Collections.emptyList() : sale.getItems();
        List<BigDecimal> discounts = new ArrayList<>(Collections.nCopies(items.size(), ZERO));
        if (items.isEmpty()) return discounts;

        BigDecimal totalGross = items.stream().map(this::saleLineGross).reduce(ZERO, BigDecimal::add);
        BigDecimal discount = n(sale.getDiscountAmount()).max(ZERO).min(totalGross);
        if (totalGross.signum() <= 0 || discount.signum() <= 0) return discounts;

        BigDecimal allocated = ZERO;
        for (int i = 0; i < items.size(); i++) {
            BigDecimal lineGross = saleLineGross(items.get(i));
            BigDecimal lineDisc = (i == items.size() - 1)
                    ? discount.subtract(allocated)
                    : discount.multiply(lineGross).divide(totalGross, 2, RoundingMode.HALF_UP);
            if (i < items.size() - 1) allocated = allocated.add(lineDisc);
            discounts.set(i, lineDisc.max(ZERO));
        }
        return discounts;
    }

    private BigDecimal saleLineCost(SaleItem item) {
        BigDecimal qty = BigDecimal.valueOf(item.getQuantity());
        if (item.getCostPriceAtSale() != null && item.getCostPriceAtSale().signum() > 0) {
            return item.getCostPriceAtSale().multiply(qty);
        }
        Product product = item.getProduct();
        return product == null ? ZERO : productCost(product).multiply(qty);
    }

    public InventoryReportResponse stockSummary() {
        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal totalQty = ZERO;
        BigDecimal totalValue = ZERO;

        for (Product product : products()) {
            BigDecimal qty = quantity(product);
            BigDecimal cost = productCost(product);
            BigDecimal value = qty.multiply(cost);
            totalQty = totalQty.add(qty);
            totalValue = totalValue.add(value);
            rows.add(row(
                    "productId", product.getId(),
                    "productName", product.getName(),
                    "productCode", product.getCode(),
                    "category", category(product),
                    "quantity", qty,
                    "unit", unitLabel(product),
                    "unitCost", money(cost),
                    "stockValue", money(value)
            ));
        }

        InventoryReportResponse result = response("Stock Summary", null, null, rows);
        result.setTotalQuantity(totalQty);
        result.setTotalStockValue(money(totalValue));
        return result;
    }

    public InventoryReportResponse itemDetails(Long productId) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + productId));

        BigDecimal currentQty = quantity(product);
        BigDecimal stockValue = currentQty.multiply(productCost(product));
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row(
                "productId", product.getId(),
                "productName", product.getName(),
                "productCode", product.getCode(),
                "category", category(product),
                "barcode", product.getBarcode(),
                "hsnSacCode", product.getHsnSacCode(),
                "gstRate", product.getGstRate(),
                "cessRate", product.getCessRate(),
                "purchasePrice", money(product.getPurchasePrice()),
                "sellingPrice", money(product.getSellingPrice()),
                "costPrice", money(productCost(product)),
                "openingQuantity", n(product.getOpeningStockQuantity()),
                "currentQuantity", currentQty,
                "reorderLevel", n(product.getReorderLevel()),
                "unit", unitLabel(product),
                "stockValue", money(stockValue)
        ));
        InventoryReportResponse result = response("Item Details", null, null, rows);
        result.setTotalQuantity(currentQty);
        result.setTotalStockValue(money(stockValue));
        return result;
    }

    // 2. STOCK DETAILS (Supports FY & Custom Date Range)
    public InventoryReportResponse stockDetails(LocalDate from, LocalDate to) {
        LocalDate[] range = resolveFinancialYear(from, to);
        LocalDate fyStart = range[0];
        LocalDate fyEnd = range[1];

        List<Sale> allSales = saleRepository.findAll();
        List<Purchase> allPurchases = purchaseRepository.findAll();

        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal totalQty = ZERO;
        BigDecimal totalValue = ZERO;

        for (Product product : products()) {
            Long pid = product.getId();
            LocalDate movementEnd = fyEnd.plusDays(1);
            BigDecimal periodIn = purchaseQuantityBetween(allPurchases, pid, fyStart, movementEnd);
            BigDecimal periodOut = saleQuantityBetween(allSales, pid, fyStart, movementEnd);
            BigDecimal afterPeriodIn = purchaseQuantityBetween(
                    allPurchases, pid, movementEnd, null);
            BigDecimal afterPeriodOut = saleQuantityBetween(
                    allSales, pid, movementEnd, null);

            // Reconcile report closing stock to the product's persisted current balance.
            BigDecimal closingQty = quantity(product).subtract(afterPeriodIn).add(afterPeriodOut);
            BigDecimal periodOpening = closingQty.subtract(periodIn).add(periodOut);
            BigDecimal cost = productCost(product);
            BigDecimal stockVal = closingQty.multiply(cost);

            totalQty = totalQty.add(closingQty);
            totalValue = totalValue.add(stockVal);

            rows.add(row(
                    "productId", pid,
                    "barcode", product.getBarcode(),
                    "productName", product.getName(),
                    "category", category(product),
                    "unit", unitLabel(product),
                    "openingQuantity", periodOpening,
                    "inwardQuantity", periodIn,
                    "outwardQuantity", periodOut,
                    "closingQuantity", closingQty,
                    "reorderLevel", n(product.getReorderLevel()),
                    "purchasePrice", money(product.getPurchasePrice()),
                    "sellingPrice", money(product.getSellingPrice()),
                    "stockValue", money(stockVal)
            ));
        }

        InventoryReportResponse res = response("Stock Details", fyStart, fyEnd, rows);
        res.setTotalQuantity(totalQty);
        res.setTotalStockValue(money(totalValue));
        return res;
    }

    // 4. LOW STOCK SUMMARY (Includes 0-stock items even when reorderLevel == 0)
    public InventoryReportResponse lowStock() {
        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal totalShortage = ZERO;

        for (Product product : products()) {
            BigDecimal reorder = n(product.getReorderLevel());
            BigDecimal current = quantity(product);

            boolean isOutOfStock = current.signum() <= 0;
            boolean isBelowReorder = reorder.signum() > 0 && current.compareTo(reorder) <= 0;

            if (isOutOfStock || isBelowReorder) {
                BigDecimal shortage = reorder.subtract(current).max(ZERO);
                totalShortage = totalShortage.add(shortage);

                rows.add(row(
                        "productId", product.getId(),
                        "productName", product.getName(),
                        "productCode", product.getCode(),
                        "category", category(product),
                        "currentQuantity", current,
                        "reorderLevel", reorder,
                        "unit", unitLabel(product),
                        "shortageQuantity", shortage,
                        "status", isOutOfStock ? "OUT_OF_STOCK" : "LOW_STOCK"
                ));
            }
        }

        InventoryReportResponse res = response("Low Stock Summary", null, null, rows);
        res.setTotalQuantity(totalShortage);
        return res;
    }

    // 6. ITEM-WISE PROFIT AND LOSS (Uses Financial Year default & populates all totals)
    public InventoryReportResponse itemProfitLoss(LocalDate from, LocalDate to) {
        LocalDate[] range = resolveFinancialYear(from, to);
        Map<Long, Map<String, Object>> grouped = new LinkedHashMap<>();

        for (Product product : products()) {
            grouped.put(product.getId(), row(
                    "productId", product.getId(),
                    "productName", product.getName(),
                    "category", category(product),
                    "quantitySold", ZERO,
                    "grossSales", ZERO,
                    "discount", ZERO,
                    "netSales", ZERO,
                    "cost", ZERO,
                    "profit", ZERO
            ));
        }

        for (Sale sale : sales(range[0], range[1])) {
            List<SaleItem> items = sale.getItems();
            if (items == null) continue;
            List<BigDecimal> lineDiscounts = allocatedDiscountsByIndex(sale);

            for (int i = 0; i < items.size(); i++) {
                SaleItem item = items.get(i);
                Product product = item.getProduct();
                if (product == null) continue;

                Map<String, Object> data = grouped.computeIfAbsent(product.getId(), k -> row(
                        "productId", product.getId(),
                        "productName", product.getName(),
                        "category", category(product),
                        "quantitySold", ZERO,
                        "grossSales", ZERO,
                        "discount", ZERO,
                        "netSales", ZERO,
                        "cost", ZERO,
                        "profit", ZERO
                ));

                BigDecimal qty = BigDecimal.valueOf(item.getQuantity());
                BigDecimal gross = saleLineGross(item);
                BigDecimal discount = lineDiscounts.get(i);
                BigDecimal net = gross.subtract(discount).max(ZERO);
                BigDecimal cost = saleLineCost(item);
                BigDecimal profit = net.subtract(cost);

                data.put("quantitySold", ((BigDecimal) data.get("quantitySold")).add(qty));
                data.put("grossSales", money(((BigDecimal) data.get("grossSales")).add(gross)));
                data.put("discount", money(((BigDecimal) data.get("discount")).add(discount)));
                data.put("netSales", money(((BigDecimal) data.get("netSales")).add(net)));
                data.put("cost", money(((BigDecimal) data.get("cost")).add(cost)));
                data.put("profit", money(((BigDecimal) data.get("profit")).add(profit)));
            }
        }

        List<Map<String, Object>> rows = new ArrayList<>(grouped.values());
        BigDecimal totalQty = ZERO, totalSales = ZERO, totalDiscount = ZERO, totalCost = ZERO, totalProfit = ZERO;

        for (Map<String, Object> r : rows) {
            totalQty = totalQty.add((BigDecimal) r.get("quantitySold"));
            totalSales = totalSales.add((BigDecimal) r.get("netSales"));
            totalDiscount = totalDiscount.add((BigDecimal) r.get("discount"));
            totalCost = totalCost.add((BigDecimal) r.get("cost"));
            totalProfit = totalProfit.add((BigDecimal) r.get("profit"));
        }

        InventoryReportResponse result = response("Item Wise Profit And Loss", range[0], range[1], rows);
        result.setTotalQuantity(totalQty);
        result.setTotalSales(money(totalSales));
        result.setTotalDiscount(money(totalDiscount));
        result.setTotalCost(money(totalCost));
        result.setTotalProfit(money(totalProfit));
        return result;
    }

    // 7. CATEGORY-WISE PROFIT AND LOSS (Populates top-level totals)
    public InventoryReportResponse categoryProfitLoss(LocalDate from, LocalDate to) {
        LocalDate[] range = resolveFinancialYear(from, to);
        Map<String, Map<String, Object>> grouped = new LinkedHashMap<>();

        for (Product product : products()) {
            String cat = category(product);
            grouped.putIfAbsent(cat, row(
                    "category", cat,
                    "quantitySold", ZERO,
                    "netSales", ZERO,
                    "discount", ZERO,
                    "cost", ZERO,
                    "profit", ZERO
            ));
        }

        for (Sale sale : sales(range[0], range[1])) {
            List<SaleItem> items = sale.getItems();
            if (items == null) continue;
            List<BigDecimal> lineDiscounts = allocatedDiscountsByIndex(sale);

            for (int i = 0; i < items.size(); i++) {
                SaleItem item = items.get(i);
                Product product = item.getProduct();
                if (product == null) continue;

                String cat = category(product);
                Map<String, Object> data = grouped.computeIfAbsent(cat, k -> row(
                        "category", cat,
                        "quantitySold", ZERO,
                        "netSales", ZERO,
                        "discount", ZERO,
                        "cost", ZERO,
                        "profit", ZERO
                ));

                BigDecimal qty = BigDecimal.valueOf(item.getQuantity());
                BigDecimal gross = saleLineGross(item);
                BigDecimal discount = lineDiscounts.get(i);
                BigDecimal net = gross.subtract(discount).max(ZERO);
                BigDecimal cost = saleLineCost(item);
                BigDecimal profit = net.subtract(cost);

                data.put("quantitySold", ((BigDecimal) data.get("quantitySold")).add(qty));
                data.put("netSales", money(((BigDecimal) data.get("netSales")).add(net)));
                data.put("discount", money(((BigDecimal) data.get("discount")).add(discount)));
                data.put("cost", money(((BigDecimal) data.get("cost")).add(cost)));
                data.put("profit", money(((BigDecimal) data.get("profit")).add(profit)));
            }
        }

        List<Map<String, Object>> rows = new ArrayList<>(grouped.values());
        BigDecimal totalQty = ZERO, totalSales = ZERO, totalDiscount = ZERO, totalCost = ZERO, totalProfit = ZERO;
        for (Map<String, Object> r : rows) {
            totalQty = totalQty.add((BigDecimal) r.get("quantitySold"));
            totalSales = totalSales.add((BigDecimal) r.get("netSales"));
            totalDiscount = totalDiscount.add((BigDecimal) r.get("discount"));
            totalCost = totalCost.add((BigDecimal) r.get("cost"));
            totalProfit = totalProfit.add((BigDecimal) r.get("profit"));
        }

        InventoryReportResponse result = response("Category Wise Profit And Loss", range[0], range[1], rows);
        result.setTotalQuantity(totalQty);
        result.setTotalSales(money(totalSales));
        result.setTotalDiscount(money(totalDiscount));
        result.setTotalCost(money(totalCost));
        result.setTotalProfit(money(totalProfit));
        return result;
    }

    public InventoryReportResponse itemParty(LocalDate from, LocalDate to) {
        Map<String, Map<String, Object>> grouped = new LinkedHashMap<>();
        LocalDate[] range = resolveFinancialYear(from, to);
        BigDecimal totalQuantity = ZERO;
        BigDecimal totalSales = ZERO;
        BigDecimal totalPurchases = ZERO;

        for (Sale sale : sales(range[0], range[1])) {
            if (sale.getItems() == null) continue;
            List<BigDecimal> discounts = allocatedDiscountsByIndex(sale);
            for (int i = 0; i < sale.getItems().size(); i++) {
                SaleItem item = sale.getItems().get(i);
                Product product = item.getProduct();
                if (product == null) continue;
                String key = "SALE|" + product.getId() + "|" + sale.getCustomerName();
                Map<String, Object> data = grouped.computeIfAbsent(key, k -> row(
                        "transactionType", "SALE",
                        "partyName", sale.getCustomerName(),
                        "productId", product.getId(),
                        "productName", product.getName(),
                        "quantity", ZERO,
                        "amount", ZERO
                ));
                BigDecimal qty = BigDecimal.valueOf(item.getQuantity());
                BigDecimal net = saleLineGross(item).subtract(discounts.get(i)).max(ZERO);
                data.put("quantity", ((BigDecimal) data.get("quantity")).add(qty));
                data.put("amount", ((BigDecimal) data.get("amount")).add(net));
                totalQuantity = totalQuantity.add(qty);
                totalSales = totalSales.add(net);
            }
        }

        for (Purchase purchase : purchases(range[0], range[1])) {
            if (purchase.getItems() == null) continue;
            for (PurchaseItem item : purchase.getItems()) {
                Product product = item.getProduct();
                if (product == null) continue;
                String key = "PURCHASE|" + product.getId() + "|" + purchase.getSupplierName();
                Map<String, Object> data = grouped.computeIfAbsent(key, k -> row(
                        "transactionType", "PURCHASE",
                        "partyName", purchase.getSupplierName(),
                        "productId", product.getId(),
                        "productName", product.getName(),
                        "quantity", ZERO,
                        "amount", ZERO
                ));
                data.put("quantity", ((BigDecimal) data.get("quantity")).add(BigDecimal.valueOf(item.getQuantity())));
                data.put("amount", ((BigDecimal) data.get("amount")).add(n(item.getPrice()).multiply(BigDecimal.valueOf(item.getQuantity()))));
                totalQuantity = totalQuantity.add(BigDecimal.valueOf(item.getQuantity()));
                totalPurchases = totalPurchases.add(n(item.getPrice()).multiply(BigDecimal.valueOf(item.getQuantity())));
            }
        }

        List<Map<String, Object>> rows = new ArrayList<>(grouped.values());
        InventoryReportResponse result = response("Item Report By Party", range[0], range[1], rows);
        result.setTotalQuantity(totalQuantity);
        result.setTotalSales(money(totalSales));
        result.setTotalPurchases(money(totalPurchases));
        return result;
    }

    public InventoryReportResponse salesByCategory(LocalDate from, LocalDate to) {
        LocalDate[] range = resolveFinancialYear(from, to);
        Map<String, Map<String, Object>> grouped = new LinkedHashMap<>();
        for (Product product : products()) {
            String cat = category(product);
            grouped.putIfAbsent(cat, row(
                    "category", cat,
                    "quantitySold", ZERO,
                    "grossSales", ZERO,
                    "discount", ZERO,
                    "netSales", ZERO
            ));
        }
        for (Sale sale : sales(range[0], range[1])) {
            if (sale.getItems() == null) continue;
            List<BigDecimal> discounts = allocatedDiscountsByIndex(sale);
            for (int i = 0; i < sale.getItems().size(); i++) {
                SaleItem item = sale.getItems().get(i);
                Product product = item.getProduct();
                if (product == null) continue;
                String cat = category(product);
                Map<String, Object> data = grouped.computeIfAbsent(cat, k -> row(
                        "category", cat,
                        "quantitySold", ZERO,
                        "grossSales", ZERO,
                        "discount", ZERO,
                        "netSales", ZERO
                ));
                BigDecimal gross = saleLineGross(item);
                BigDecimal discount = discounts.get(i);
                data.put("quantitySold", ((BigDecimal) data.get("quantitySold")).add(BigDecimal.valueOf(item.getQuantity())));
                data.put("grossSales", money(((BigDecimal) data.get("grossSales")).add(gross)));
                data.put("discount", money(((BigDecimal) data.get("discount")).add(discount)));
                data.put("netSales", money(((BigDecimal) data.get("netSales")).add(gross.subtract(discount).max(ZERO))));
            }
        }

        InventoryReportResponse result = response("Sales By Item Category", range[0], range[1],
                new ArrayList<>(grouped.values()));
        BigDecimal sales = ZERO, discount = ZERO, quantity = ZERO;
        for (Map<String, Object> r : result.getRows()) {
            sales = sales.add((BigDecimal) r.get("netSales"));
            discount = discount.add((BigDecimal) r.get("discount"));
            quantity = quantity.add((BigDecimal) r.get("quantitySold"));
        }
        result.setTotalQuantity(quantity);
        result.setTotalSales(money(sales));
        result.setTotalDiscount(money(discount));
        return result;
    }

    public InventoryReportResponse purchasesByCategory(LocalDate from, LocalDate to) {
        LocalDate[] range = resolveFinancialYear(from, to);
        Map<String, Map<String, Object>> grouped = new LinkedHashMap<>();
        for (Product product : products()) {
            String cat = category(product);
            grouped.putIfAbsent(cat, row(
                    "category", cat,
                    "quantityPurchased", ZERO,
                    "purchaseAmount", ZERO
            ));
        }
        for (Purchase purchase : purchases(range[0], range[1])) {
            if (purchase.getItems() == null) continue;
            for (PurchaseItem item : purchase.getItems()) {
                Product product = item.getProduct();
                if (product == null) continue;
                String cat = category(product);
                Map<String, Object> data = grouped.computeIfAbsent(cat, k -> row(
                        "category", cat,
                        "quantityPurchased", ZERO,
                        "purchaseAmount", ZERO
                ));
                BigDecimal qty = BigDecimal.valueOf(item.getQuantity());
                BigDecimal amount = n(item.getPrice()).multiply(qty);
                data.put("quantityPurchased", ((BigDecimal) data.get("quantityPurchased")).add(qty));
                data.put("purchaseAmount", money(((BigDecimal) data.get("purchaseAmount")).add(amount)));
            }
        }

        InventoryReportResponse result = response("Purchases By Item Category", range[0], range[1],
                new ArrayList<>(grouped.values()));
        BigDecimal purchases = ZERO, quantity = ZERO;
        for (Map<String, Object> r : result.getRows()) {
            purchases = purchases.add((BigDecimal) r.get("purchaseAmount"));
            quantity = quantity.add((BigDecimal) r.get("quantityPurchased"));
        }
        result.setTotalQuantity(quantity);
        result.setTotalPurchases(money(purchases));
        return result;
    }

    public InventoryReportResponse stockByCategory() {
        Map<String, Map<String, Object>> grouped = new LinkedHashMap<>();
        for (Product product : products()) {
            String cat = category(product);
            Map<String, Object> data = grouped.computeIfAbsent(cat, k -> row(
                    "category", cat,
                    "itemCount", 0,
                    "quantity", ZERO,
                    "stockValue", ZERO
            ));
            BigDecimal qty = quantity(product);
            BigDecimal value = qty.multiply(productCost(product));
            data.put("itemCount", (Integer) data.get("itemCount") + 1);
            data.put("quantity", ((BigDecimal) data.get("quantity")).add(qty));
            data.put("stockValue", money(((BigDecimal) data.get("stockValue")).add(value)));
        }

        InventoryReportResponse result = response("Stock Summary By Item Category", null, null,
                new ArrayList<>(grouped.values()));
        BigDecimal totalQty = ZERO, totalValue = ZERO;
        for (Map<String, Object> r : result.getRows()) {
            totalQty = totalQty.add((BigDecimal) r.get("quantity"));
            totalValue = totalValue.add((BigDecimal) r.get("stockValue"));
        }
        result.setTotalQuantity(totalQty);
        result.setTotalStockValue(money(totalValue));
        return result;
    }

    public InventoryReportResponse itemDiscounts(LocalDate from, LocalDate to) {
        LocalDate[] range = resolveFinancialYear(from, to);
        Map<Long, Map<String, Object>> grouped = new LinkedHashMap<>();
        for (Product product : products()) {
            grouped.put(product.getId(), row(
                    "productId", product.getId(),
                    "productName", product.getName(),
                    "category", category(product),
                    "quantitySold", ZERO,
                    "grossSales", ZERO,
                    "discount", ZERO,
                    "netSales", ZERO
            ));
        }
        for (Sale sale : sales(range[0], range[1])) {
            if (sale.getItems() == null) continue;
            List<BigDecimal> discounts = allocatedDiscountsByIndex(sale);
            for (int i = 0; i < sale.getItems().size(); i++) {
                SaleItem item = sale.getItems().get(i);
                Product product = item.getProduct();
                if (product == null) continue;
                Map<String, Object> data = grouped.computeIfAbsent(product.getId(), k -> row(
                        "productId", product.getId(),
                        "productName", product.getName(),
                        "category", category(product),
                        "quantitySold", ZERO,
                        "grossSales", ZERO,
                        "discount", ZERO,
                        "netSales", ZERO
                ));
                BigDecimal gross = saleLineGross(item);
                BigDecimal discount = discounts.get(i);
                data.put("quantitySold", ((BigDecimal) data.get("quantitySold")).add(BigDecimal.valueOf(item.getQuantity())));
                data.put("grossSales", money(((BigDecimal) data.get("grossSales")).add(gross)));
                data.put("discount", money(((BigDecimal) data.get("discount")).add(discount)));
                data.put("netSales", money(((BigDecimal) data.get("netSales")).add(gross.subtract(discount).max(ZERO))));
            }
        }

        List<Map<String, Object>> rows = new ArrayList<>(grouped.values());
        BigDecimal totalDiscount = rows.stream()
                .map(r -> (BigDecimal) r.get("discount"))
                .reduce(ZERO, BigDecimal::add);
        InventoryReportResponse result = response("Item Wise Discount", range[0], range[1], rows);
        BigDecimal totalSales = rows.stream()
                .map(r -> (BigDecimal) r.get("netSales"))
                .reduce(ZERO, BigDecimal::add);
        BigDecimal totalQuantity = rows.stream()
                .map(r -> (BigDecimal) r.get("quantitySold"))
                .reduce(ZERO, BigDecimal::add);
        result.setTotalQuantity(totalQuantity);
        result.setTotalSales(money(totalSales));
        result.setTotalDiscount(money(totalDiscount));
        return result;
    }
}