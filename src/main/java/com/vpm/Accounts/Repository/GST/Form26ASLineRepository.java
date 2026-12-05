package com.vpm.Accounts.Repository.GST;

import com.vpm.Accounts.Entity.GST.Form26ASLine;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface Form26ASLineRepository extends JpaRepository<Form26ASLine, Long> {
    List<Form26ASLine> findByFyStart(int fyStart);
}