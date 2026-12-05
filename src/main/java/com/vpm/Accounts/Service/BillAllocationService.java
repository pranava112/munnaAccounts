package com.vpm.Accounts.Service;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.vpm.Accounts.Entity.*;
import com.vpm.Accounts.Repository.*;

@Service
public class BillAllocationService {
    private final SaleRepository sales;
    private final PurchaseRepository purchases;
    private final AccountRepository accounts;

    public BillAllocationService(SaleRepository sales, PurchaseRepository purchases, AccountRepository accounts) {
        this.sales = sales;
        this.purchases = purchases;
        this.accounts = accounts;
    }

    private BigDecimal zero(BigDecimal amount) { return amount == null ? BigDecimal.ZERO : amount; }

    private String reference(String current, String voucher, boolean reverse) {
        java.util.Set<String> refs = new java.util.LinkedHashSet<>();
        if (current != null && !current.isBlank()) refs.addAll(java.util.Arrays.asList(current.split(", ")));
        if (reverse) refs.remove(voucher); else refs.add(voucher);
        return refs.isEmpty() ? null : String.join(", ", refs);
    }

    @Transactional
    public void apply(JournalEntry entry, boolean reverse) {
        if (entry.getBillAllocations() == null || entry.getBillAllocations().isEmpty()) return;
        String type = entry.getVoucherType() == null ? "" : entry.getVoucherType().toUpperCase();
        if (!type.equals("PAYMENT") && !type.equals("RECEIPT") && !type.equals("JOURNAL")) {
            throw new IllegalArgumentException("Bill allocation requires a Payment, Receipt or Journal voucher");
        }
        Map<Long, BigDecimal> remaining = new HashMap<>();
        for (JournalEntryLine line : entry.getLines()) {
            BigDecimal signed = zero(line.getDebit()).subtract(zero(line.getCredit()));
            remaining.merge(line.getAccount().getId(), signed, BigDecimal::add);
        }
        for (BillAllocation allocation : entry.getBillAllocations()) {
            BigDecimal amount = allocation.getAmount();
            if (amount == null || amount.signum() <= 0 || amount.scale() > 2 || allocation.getBillId() == null) {
                throw new IllegalArgumentException("Select a bill and a positive allocation with at most two decimal places");
            }
            boolean sale = "SALE".equals(allocation.getBillType());
            if (!sale && !"PURCHASE".equals(allocation.getBillType())) {
                throw new IllegalArgumentException("Bill type must be SALE or PURCHASE");
            }
            if ((sale && type.equals("PAYMENT")) || (!sale && type.equals("RECEIPT"))) {
                throw new IllegalArgumentException("Use Receipt for customer bills and Payment for supplier bills");
            }
            Sale customerBill = sale ? sales.findForSettlement(allocation.getBillId()).orElseThrow(
                    () -> new IllegalArgumentException("Sales bill not found")) : null;
            Purchase supplierBill = !sale ? purchases.findForSettlement(allocation.getBillId()).orElseThrow(
                    () -> new IllegalArgumentException("Purchase bill not found")) : null;
            String party = sale ? customerBill.getCustomerName() : supplierBill.getSupplierName();
            Account account = accounts.findFirstByNameIgnoreCase(party).orElseThrow(
                    () -> new IllegalArgumentException("Create the party ledger before allocating this bill: " + party));
            BigDecimal capacity = remaining.getOrDefault(account.getId(), BigDecimal.ZERO);
            BigDecimal signedAmount = sale ? amount.negate() : amount;
            if (!reverse && (sale ? capacity.negate() : capacity).compareTo(amount) < 0) {
                throw new IllegalArgumentException("Bill allocation exceeds the amount posted to " + party);
            }
            remaining.put(account.getId(), capacity.subtract(signedAmount));
            BigDecimal settled = zero(sale ? customerBill.getSettledAmount() : supplierBill.getSettledAmount());
            BigDecimal total = zero(sale ? customerBill.getGrandTotal() : supplierBill.getGrandTotal())
                    .subtract(sale ? zero(customerBill.getCommissionAmount()) : BigDecimal.ZERO);
            BigDecimal paid = zero(sale ? customerBill.getCashPaid() : supplierBill.getCashPaid());
            if (sale) paid = paid.add(zero(customerBill.getCreditAppliedAmount()));
            BigDecimal updated = reverse ? settled.subtract(amount) : settled.add(amount);
            if (updated.signum() < 0 || paid.add(updated).compareTo(total) > 0) {
                throw new IllegalArgumentException("Allocation exceeds the outstanding bill balance; reload the bill");
            }
            if (sale) {
                customerBill.setSettledAmount(updated);
                customerBill.setSettlementReference(reference(customerBill.getSettlementReference(), entry.getVoucherNumber(), reverse));
            } else {
                supplierBill.setSettledAmount(updated);
                supplierBill.setSettlementReference(reference(supplierBill.getSettlementReference(), entry.getVoucherNumber(), reverse));
            }
        }
    }
}
