package com.vpm.Accounts.Repository.GST;

import com.vpm.Accounts.Entity.GST.IncomeTaxPayment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface IncomeTaxPaymentRepository extends JpaRepository<IncomeTaxPayment, Long> {
    List<IncomeTaxPayment> findByFyStartOrderByPaymentDateAsc(int fyStart);
}