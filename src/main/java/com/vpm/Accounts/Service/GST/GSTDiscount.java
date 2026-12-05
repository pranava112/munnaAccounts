package com.vpm.Accounts.Service.GST;
import java.math.BigDecimal;
import java.math.RoundingMode;
public final class GSTDiscount {
    private GSTDiscount(){}
    public static BigDecimal calculate(boolean enabled,String type,BigDecimal value,BigDecimal subtotal){
        if(!enabled)return BigDecimal.ZERO;
        value=value==null?BigDecimal.ZERO:value;
        if(value.signum()<0)throw new IllegalArgumentException("Discount cannot be negative");
        if("FIXED".equalsIgnoreCase(type) || "FIXED AMOUNT".equalsIgnoreCase(type)){
            if(value.compareTo(subtotal)>0)throw new IllegalArgumentException("Discount exceeds subtotal");return value.setScale(2,RoundingMode.HALF_UP);
        }
        if(value.compareTo(new BigDecimal("100"))>0)throw new IllegalArgumentException("Discount percentage exceeds 100");
        return subtotal.multiply(value).divide(new BigDecimal("100"),2,RoundingMode.HALF_UP);
    }
}
