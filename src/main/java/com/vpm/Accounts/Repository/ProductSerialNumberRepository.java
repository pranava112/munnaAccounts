package com.vpm.Accounts.Repository;

import com.vpm.Accounts.Entity.ProductSerialNumber;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ProductSerialNumberRepository extends JpaRepository<ProductSerialNumber, Long> {
    Optional<ProductSerialNumber> findBySerialNumberIgnoreCase(String serialNumber);
    List<ProductSerialNumber> findAllByProduct_IdAndStatus(Long productId, String status);
}
