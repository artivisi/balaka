package com.artivisi.accountingfinance.repository;

import com.artivisi.accountingfinance.entity.DecisionRequestEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface DecisionRequestEventRepository extends JpaRepository<DecisionRequestEvent, UUID> {

    List<DecisionRequestEvent> findByRequestIdOrderByCreatedAtAsc(UUID requestId);
}
