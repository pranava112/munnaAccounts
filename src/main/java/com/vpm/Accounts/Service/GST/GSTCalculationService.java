package com.vpm.Accounts.Service.GST;

import java.math.BigDecimal;
import java.math.RoundingMode;

import org.springframework.stereotype.Service;

import com.vpm.Accounts.DTO.GST.GSTCalculationRequest;
import com.vpm.Accounts.DTO.GST.GSTCalculationResponse;

@Service

public class GSTCalculationService {

    private static final int SCALE=2;

    public static BigDecimal[] splitIntraStateTax(BigDecimal totalIntraStateTax) {
        BigDecimal total = (totalIntraStateTax == null ? BigDecimal.ZERO : totalIntraStateTax)
                .setScale(SCALE, RoundingMode.HALF_UP);
        if (total.signum() == 0) return new BigDecimal[]{BigDecimal.ZERO.setScale(SCALE), BigDecimal.ZERO.setScale(SCALE)};
        BigDecimal cgst = total.divide(BigDecimal.valueOf(2), SCALE, RoundingMode.HALF_UP);
        BigDecimal sgst = total.subtract(cgst).setScale(SCALE, RoundingMode.HALF_UP);
        return new BigDecimal[]{cgst, sgst};
    }

    public GSTCalculationResponse calculate(GSTCalculationRequest request){
        validate(request);

        BigDecimal amount = request.getTaxableAmount();
        BigDecimal rate = request.getGstRate();
        BigDecimal cessRate = request.getCessRate() == null
                ? BigDecimal.ZERO
                : request.getCessRate();

        BigDecimal taxableAmount;

        if(request.isTaxInclusive()){
            BigDecimal divisor = BigDecimal.valueOf(100).add(rate).add(cessRate);
            taxableAmount = amount.multiply(BigDecimal.valueOf(100))
                    .divide(divisor, 6, RoundingMode.HALF_UP);
        }else{
            taxableAmount = amount;
        }

        taxableAmount = taxableAmount.setScale(SCALE,RoundingMode.HALF_UP);

        BigDecimal totalTax = taxableAmount.multiply(rate)
                .divide(BigDecimal.valueOf(100), SCALE, RoundingMode.HALF_UP);

        BigDecimal cgst = BigDecimal.ZERO;

        BigDecimal sgst = BigDecimal.ZERO;

        BigDecimal igst = BigDecimal.ZERO;

        boolean intraState = request.getSupplierStateCode().trim()
                .equalsIgnoreCase(request.getCustomerStateCode().trim());

        if(intraState){
            BigDecimal[] split = splitIntraStateTax(totalTax);
            cgst = split[0];
            sgst = split[1];
            totalTax = cgst.add(sgst);

        }
        else{igst = totalTax;}

         BigDecimal cess =
                taxableAmount
                        .multiply(cessRate)
                        .divide(
                                BigDecimal.valueOf(100),
                                SCALE,
                                RoundingMode.HALF_UP);

        if (request.isTaxInclusive()) {
            BigDecimal roundedGross = amount.setScale(SCALE, RoundingMode.HALF_UP);
            BigDecimal residual = roundedGross.subtract(taxableAmount).subtract(totalTax).subtract(cess);
            if (rate.signum() > 0) {
                totalTax = totalTax.add(residual);
                if (intraState) {
                    BigDecimal[] split = splitIntraStateTax(totalTax);
                    cgst = split[0];
                    sgst = split[1];
                    totalTax = cgst.add(sgst);
                } else igst = totalTax;
            } else if (cessRate.signum() > 0) cess = cess.add(residual);
            totalTax = cgst.add(sgst).add(igst);
        }
        if (request.isTaxInclusive() && intraState) {
            BigDecimal roundedGross = amount.setScale(SCALE, RoundingMode.HALF_UP);
            taxableAmount = roundedGross.subtract(cgst).subtract(sgst).subtract(cess).setScale(SCALE, RoundingMode.HALF_UP);
            if (taxableAmount.signum() < 0) taxableAmount = BigDecimal.ZERO.setScale(SCALE);
        }
        BigDecimal finalTax =
                totalTax.add(cess);

        BigDecimal invoiceTotal =
                taxableAmount.add(finalTax);

        GSTCalculationResponse response =
                new GSTCalculationResponse();

        response.setTaxableAmount(
                taxableAmount);

        response.setCgst(cgst);

        response.setSgst(sgst);

        response.setIgst(igst);

        response.setCess(cess);

        response.setTotalTax(finalTax);

        response.setInvoiceTotal(invoiceTotal);

        response.setTaxType(
                intraState ? "INTRA_STATE" : "INTER_STATE");

        return response;
    }

    private void validate(
            GSTCalculationRequest request) {

        if (request == null || request.getTaxableAmount() == null ||
                request.getTaxableAmount()
                        .compareTo(BigDecimal.ZERO) < 0) {

            throw new IllegalArgumentException(
                    "Invalid taxable amount");
        }

        if (request.getGstRate() == null ||
                request.getGstRate()
                        .compareTo(BigDecimal.ZERO) < 0 ||
                request.getGstRate().compareTo(BigDecimal.valueOf(100)) > 0) {

            throw new IllegalArgumentException(
                    "Invalid GST rate");
        }

        if (request.getSupplierStateCode() == null
                || !request.getSupplierStateCode().trim().matches("\\d{2}")
                || request.getCustomerStateCode() == null
                || !request.getCustomerStateCode().trim().matches("\\d{2}")) {

            throw new IllegalArgumentException(
                    "Supplier and customer state are required");
        }
        if (request.getCessRate() != null && (request.getCessRate().signum() < 0
                || request.getCessRate().compareTo(BigDecimal.valueOf(100)) > 0)) {
            throw new IllegalArgumentException("Invalid cess rate");
        }
    

        
    }
    
}
