package com.artivisi.accountingfinance.repository;

import com.artivisi.accountingfinance.entity.DataImportWindow;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface DataImportWindowRepository extends JpaRepository<DataImportWindow, UUID> {

    /** Windows that are neither closed nor expired at {@code now}, the one ending last first. */
    List<DataImportWindow> findByClosedAtIsNullAndExpiresAtAfterOrderByExpiresAtDesc(LocalDateTime now);
}
