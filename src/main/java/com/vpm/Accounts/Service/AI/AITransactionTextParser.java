package com.vpm.Accounts.Service.AI;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.vpm.Accounts.DTO.AI.AIAccountDTO;
import com.vpm.Accounts.DTO.AI.AIJournalDraftDTO;
import com.vpm.Accounts.DTO.AI.AIJournalLineDTO;
import com.vpm.Accounts.DTO.AI.AIProductDTO;
import com.vpm.Accounts.DTO.AI.AITransactionDraftDTO;
import com.vpm.Accounts.DTO.AI.AITransactionItemDTO;

@Service
public class AITransactionTextParser {

    private static final Pattern TRANSACTION_PATTERN = Pattern.compile(
            "^(purchase|purchased|buy|bought|sale|sold|sell)\\s+(.+?)\\s+(from|to)\\s+(.+?)\\s*[.!]?$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LEADING_QUANTITY = Pattern.compile(
            "^(\\d+(?:\\.\\d+)?)\\s+(.+)$");
    private static final Pattern TRAILING_QUANTITY = Pattern.compile(
            "^(.+?)\\s+(?:of\\s+)?(\\d+(?:\\.\\d+)?)$");
    private static final Pattern PAYMENT_PATTERN = Pattern.compile(
            "^(?:payment|paid)(?:\\s+voucher)?\\s+(?:of\\s+)?(?:₹|rs\\.?\\s*)?([\\d,]+(?:\\.\\d{1,2})?)\\s+to\\s+(.+?)\\s+from\\s+(.+?)\\s*[.!]?$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RECEIPT_PATTERN = Pattern.compile(
            "^(?:receipt|received|receivable)(?:\\s+voucher)?\\s+(?:of\\s+)?(?:₹|rs\\.?\\s*)?([\\d,]+(?:\\.\\d{1,2})?)\\s+from\\s+(.+?)\\s+(?:to|into)\\s+(.+?)\\s*[.!]?$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CONTRA_PATTERN = Pattern.compile(
            "^(?:contra(?:\\s+(?:voucher|transfer))?|transfer)\\s+(?:of\\s+)?(?:₹|rs\\.?\\s*)?([\\d,]+(?:\\.\\d{1,2})?)\\s+from\\s+(.+?)\\s+to\\s+(.+?)\\s*[.!]?$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern JOURNAL_PATTERN = Pattern.compile(
            "^journal(?:\\s+voucher|\\s+entry)?\\s+debit\\s+(.+?)\\s+(?:₹|rs\\.?\\s*)?([\\d,]+(?:\\.\\d{1,2})?)\\s+credit\\s+(.+?)\\s+(?:₹|rs\\.?\\s*)?([\\d,]+(?:\\.\\d{1,2})?)\\s*[.!]?$",
            Pattern.CASE_INSENSITIVE);
    private static final Set<String> IGNORED_PRODUCT_WORDS = Set.of("a", "an", "the");

    public AITransactionDraftDTO parse(
            String text,
            LocalDate date,
            List<AIAccountDTO> accounts,
            List<AIProductDTO> products) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Transaction description is required.");
        }
        if (date == null) {
            throw new IllegalArgumentException("Transaction date is required.");
        }

        Matcher transaction = TRANSACTION_PATTERN.matcher(text.trim());
        if (!transaction.matches()) {
            throw new IllegalArgumentException(
                    "Use a transaction like \"purchase of Telugu books of 15 from Sai\" "
                    + "or \"sale of Telugu books of 2 to Lakshmi\".");
        }

        String action = transaction.group(1).toLowerCase(Locale.ROOT);
        boolean purchase = List.of("purchase", "purchased", "buy", "bought").contains(action);
        String connector = transaction.group(3).toLowerCase(Locale.ROOT);
        if (purchase != "from".equals(connector)) {
            throw new IllegalArgumentException(
                    purchase
                            ? "For purchases, identify the supplier with \"from\"."
                            : "For sales, identify the customer with \"to\".");
        }

        List<String> itemClauses = Arrays.stream(transaction.group(2).split("(?i)\\s*(?:,|;|\\band\\b)\\s*"))
                .map(String::trim)
                .filter(clause -> !clause.isBlank())
                .toList();
        if (itemClauses.isEmpty()) {
            throw new IllegalArgumentException("At least one product and quantity are required.");
        }

        String counterpartyInput = transaction.group(4).trim();
        if (counterpartyInput.isBlank()) {
            throw new IllegalArgumentException("Supplier/customer name is required.");
        }

        List<String> warnings = new ArrayList<>();
        String counterpartyName = findAccount(counterpartyInput, accounts)
                .map(AIAccountDTO::getName)
                .orElseGet(() -> {
                    warnings.add("No exact existing ledger account matches \""
                            + counterpartyInput + "\". Select or create the correct account before posting.");
                    return counterpartyInput;
                });

        List<AITransactionItemDTO> items = new ArrayList<>();
        boolean allProductsMatched = true;
        for (String clause : itemClauses) {
            ParsedItem parsedItem = parseItemClause(clause);
            Optional<AIProductDTO> matchedProduct = findProduct(parsedItem.name(), products);
            String productName = matchedProduct.map(AIProductDTO::getName).orElse(parsedItem.name());
            BigDecimal unitPrice = matchedProduct
                    .map(product -> purchase ? product.getPurchasePrice() : product.getSellingPrice())
                    .orElse(null);
            if (unitPrice == null) {
                warnings.add("No matching product with a catalogue "
                        + (purchase ? "purchase" : "selling")
                        + " price was found for \"" + parsedItem.name()
                        + "\". Choose the product or enter its unit price before posting.");
            }
            if (matchedProduct.isEmpty()) {
                allProductsMatched = false;
                warnings.add("No matching active product was found for \"" + parsedItem.name()
                        + "\". Verify the product before posting.");
            }

            AITransactionItemDTO item = new AITransactionItemDTO();
            item.setProductName(productName);
            item.setProductId(matchedProduct.map(AIProductDTO::getId).orElse(null));
            item.setQuantity(parsedItem.quantity());
            item.setUnitPrice(unitPrice);
            item.setGstRate(matchedProduct.map(AIProductDTO::getGstRate).orElse(null));
            item.setCessRate(matchedProduct.map(AIProductDTO::getCessRate).orElse(null));
            item.setHsnSacCode(matchedProduct.map(AIProductDTO::getHsnSacCode).orElse(null));
            items.add(item);
        }

        AITransactionDraftDTO draft = new AITransactionDraftDTO();
        draft.setTransactionType(purchase ? "PURCHASE" : "SALES");
        draft.setDate(date);
        draft.setDescription(text.trim());
        draft.setCounterpartyName(counterpartyName);
        draft.setInvoiceTotal(null);
        draft.setConfidence(allProductsMatched && warnings.isEmpty() ? "HIGH" : "MEDIUM");
        draft.setWarnings(warnings);
        draft.setItems(items);
        return draft;
    }

    public Object parseEntry(
            String text,
            LocalDate date,
            List<AIAccountDTO> accounts,
            List<AIProductDTO> products) {
        String input = text == null ? "" : text.trim();
        if (TRANSACTION_PATTERN.matcher(input).matches()) {
            return parse(input, date, accounts, products);
        }
        return parseJournalVoucher(input, date, accounts);
    }

    private AIJournalDraftDTO parseJournalVoucher(
            String text,
            LocalDate date,
            List<AIAccountDTO> accounts) {
        if (text.isBlank()) {
            throw new IllegalArgumentException("Voucher description is required.");
        }
        if (date == null) {
            throw new IllegalArgumentException("Voucher date is required.");
        }

        Matcher payment = PAYMENT_PATTERN.matcher(text);
        Matcher receipt = RECEIPT_PATTERN.matcher(text);
        Matcher contra = CONTRA_PATTERN.matcher(text);
        Matcher journal = JOURNAL_PATTERN.matcher(text);
        if (payment.matches()) {
            BigDecimal amount = parseAmount(payment.group(1));
            return journalDraft("PAYMENT", text, date, List.of(
                    journalLine(payment.group(2), amount, BigDecimal.ZERO, accounts),
                    journalLine(payment.group(3), BigDecimal.ZERO, amount, accounts)));
        }
        if (receipt.matches()) {
            BigDecimal amount = parseAmount(receipt.group(1));
            return journalDraft("RECEIPT", text, date, List.of(
                    journalLine(receipt.group(3), amount, BigDecimal.ZERO, accounts),
                    journalLine(receipt.group(2), BigDecimal.ZERO, amount, accounts)));
        }
        if (contra.matches()) {
            BigDecimal amount = parseAmount(contra.group(1));
            return journalDraft("CONTRA", text, date, List.of(
                    journalLine(contra.group(3), amount, BigDecimal.ZERO, accounts),
                    journalLine(contra.group(2), BigDecimal.ZERO, amount, accounts)));
        }
        if (journal.matches()) {
            BigDecimal debitAmount = parseAmount(journal.group(2));
            BigDecimal creditAmount = parseAmount(journal.group(4));
            if (debitAmount.compareTo(creditAmount) != 0) {
                throw new IllegalArgumentException(
                        "Journal voucher debit and credit amounts must be equal.");
            }
            return journalDraft("JOURNAL", text, date, List.of(
                    journalLine(journal.group(1), debitAmount, BigDecimal.ZERO, accounts),
                    journalLine(journal.group(3), BigDecimal.ZERO, creditAmount, accounts)));
        }
        throw new IllegalArgumentException(
                "Voucher text must identify the amount and both ledger accounts. Examples: "
                + "\"payment of 5000 to Sai from Bank\", "
                + "\"receipt of 5000 from Sai into Bank\", "
                + "\"contra transfer of 1000 from Bank to Cash\", or "
                + "\"journal debit Rent 1000 credit Cash 1000\".");
    }

    private AIJournalDraftDTO journalDraft(
            String voucherType,
            String narration,
            LocalDate date,
            List<AIJournalLineDTO> lines) {
        AIJournalDraftDTO draft = new AIJournalDraftDTO();
        draft.setDate(date);
        draft.setVoucherType(voucherType);
        draft.setNarration(narration);
        draft.setLines(lines);
        draft.setConfidence("HIGH");
        draft.setWarnings(List.of());
        return draft;
    }

    private AIJournalLineDTO journalLine(
            String accountName,
            BigDecimal debit,
            BigDecimal credit,
            List<AIAccountDTO> accounts) {
        String requestedName = accountName.trim();
        AIAccountDTO account = findAccount(requestedName, accounts)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No exact existing ledger account matches \"" + requestedName + "\"."));
        AIJournalLineDTO line = new AIJournalLineDTO();
        line.setAccountId(account.getId());
        line.setAccountName(account.getName());
        line.setDebit(debit);
        line.setCredit(credit);
        line.setReason("Parsed from the user's voucher description");
        return line;
    }

    private BigDecimal parseAmount(String value) {
        try {
            BigDecimal amount = new BigDecimal(value.replace(",", ""));
            if (amount.signum() <= 0) {
                throw new IllegalArgumentException("Voucher amount must be greater than zero.");
            }
            return amount;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Invalid voucher amount: " + value);
        }
    }

    private ParsedItem parseItemClause(String clause) {
        String itemAndQuantity = clause.trim().replaceFirst("(?i)^of\\s+", "");
        Matcher leadingQuantity = LEADING_QUANTITY.matcher(itemAndQuantity);
        Matcher trailingQuantity = TRAILING_QUANTITY.matcher(itemAndQuantity);
        String itemName;
        String quantityText;
        if (leadingQuantity.matches()) {
            quantityText = leadingQuantity.group(1);
            itemName = leadingQuantity.group(2);
        } else if (trailingQuantity.matches()) {
            itemName = trailingQuantity.group(1);
            quantityText = trailingQuantity.group(2);
        } else {
            throw new IllegalArgumentException(
                    "Could not find a quantity for \"" + clause.trim()
                    + "\". Use a quantity before or after every product, for example "
                    + "\"purchase 10 Telugu books and 5 Hindi books from Sai\".");
        }
        BigDecimal quantity;
        try {
            quantity = new BigDecimal(quantityText);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Invalid product quantity: " + quantityText);
        }
        if (quantity.signum() <= 0) {
            throw new IllegalArgumentException("Transaction quantity must be greater than zero.");
        }
        if (itemName.isBlank()) {
            throw new IllegalArgumentException("Product name is required for every quantity.");
        }
        return new ParsedItem(itemName.trim(), quantity);
    }

    private record ParsedItem(String name, BigDecimal quantity) {
    }

    private Optional<AIAccountDTO> findAccount(String name, List<AIAccountDTO> accounts) {
        String normalizedName = normalize(name);
        return safeList(accounts).stream()
                .filter(account -> account.getName() != null
                        && normalize(account.getName()).equals(normalizedName))
                .findFirst();
    }

    private Optional<AIProductDTO> findProduct(String name, List<AIProductDTO> products) {
        String normalizedName = normalize(name);
        List<AIProductDTO> candidates = safeList(products).stream()
                .filter(product -> product.getName() != null)
                .toList();

        Optional<AIProductDTO> exact = candidates.stream()
                .filter(product -> normalize(product.getName()).equals(normalizedName))
                .findFirst();
        if (exact.isPresent()) {
            return exact;
        }

        List<String> inputWords = words(normalizedName);
        if (inputWords.isEmpty()) {
            return Optional.empty();
        }
        List<AIProductDTO> ranked = candidates.stream()
                .filter(product -> {
                    List<String> productWords = words(normalize(product.getName()));
                    return !productWords.isEmpty()
                            && inputWords.containsAll(productWords);
                })
                .sorted(Comparator.comparingInt(
                        (AIProductDTO product) ->
                                words(normalize(product.getName())).size()).reversed())
                .toList();
        if (ranked.isEmpty()) {
            return Optional.empty();
        }
        int bestMatchSize = words(normalize(ranked.get(0).getName())).size();
        long equallySpecificMatches = ranked.stream()
                .filter(product -> words(normalize(product.getName())).size() == bestMatchSize)
                .count();
        return equallySpecificMatches == 1 ? Optional.of(ranked.get(0)) : Optional.empty();
    }

    private List<String> words(String value) {
        return Arrays.stream(value.split("\\s+"))
                .filter(word -> !word.isBlank() && !IGNORED_PRODUCT_WORDS.contains(word))
                .toList();
    }

    private String normalize(String value) {
        return Arrays.stream(value.toLowerCase(Locale.ROOT)
                        .replaceAll("[^\\p{L}\\p{N}]+", " ")
                        .trim()
                        .split("\\s+"))
                .filter(word -> !word.isBlank())
                .map(this::singularize)
                .collect(Collectors.joining(" "));
    }

    private String singularize(String word) {
        if (word.length() > 4 && word.endsWith("ies")) {
            return word.substring(0, word.length() - 3) + "y";
        }
        if (word.length() > 3 && word.endsWith("s") && !word.endsWith("ss")) {
            return word.substring(0, word.length() - 1);
        }
        return word;
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }
}
