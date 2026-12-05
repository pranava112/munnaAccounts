package com.vpm.Accounts.Repository.GST;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import com.vpm.Accounts.Entity.GST.TaxInvoice;
import com.vpm.Accounts.Enum.InvoiceStatus;

public interface TaxInvoiceRepository extends JpaRepository<TaxInvoice, Long>  {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select i from TaxInvoice i where i.id=:id and i.tenantId=:tenantId")
    Optional<TaxInvoice> lockForReturn(@org.springframework.data.repository.query.Param("id") Long id,
            @org.springframework.data.repository.query.Param("tenantId") Long tenantId);


    @EntityGraph(attributePaths = "lines")
    List<TaxInvoice> findAllByOrderByInvoiceDateDesc();

    @EntityGraph(attributePaths = "lines")
    Optional<TaxInvoice> findById(Long id);

    Optional<TaxInvoice> findByInvoiceNumber(String invoiceNumber);

    Optional<TaxInvoice> findBySourceTypeAndSourceId(String sourceType, Long sourceId);

    List<TaxInvoice> findBySourceTypeAndSourceIdIn(String sourceType, Collection<Long> sourceIds);

    List<TaxInvoice> findByTransactionTypeAndInvoiceDateBetweenAndStatusIn(
            String transactionType, LocalDate from, LocalDate to,
            Collection<InvoiceStatus> statuses);

//     List<TaxInvoice> findByInvoiceDateBetweenAndStatusIn(
//             LocalDate from, LocalDate to, Collection<InvoiceStatus> statuses);

    List<TaxInvoice>
findByInvoiceDateBetweenAndStatus(
        LocalDate from,
        LocalDate to,
        InvoiceStatus status);
        
        
@EntityGraph(attributePaths = "lines")
List<TaxInvoice> findByInvoiceDateBetweenAndStatusIn(
        LocalDate from,
        LocalDate to,
        Collection<InvoiceStatus> statuses
);


    
}
