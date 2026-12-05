package com.vpm.Accounts.Exceptions;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
@RestControllerAdvice
public class VoucherExceptionHandler {
    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<Map<String, String>> invalidVoucher(RuntimeException ex) {
        return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage() == null ? "Invalid voucher" : ex.getMessage()));
    }
}
