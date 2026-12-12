package com.artivisi.accountingfinance.repository;

import com.artivisi.accountingfinance.entity.DecisionRequestTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface DecisionRequestTransactionRepository extends JpaRepository<DecisionRequestTransaction, UUID> {

    @Query("SELECT l FROM DecisionRequestTransaction l JOIN FETCH l.transaction WHERE l.request.id = :requestId "
            + "ORDER BY l.createdAt")
    List<DecisionRequestTransaction> findByRequestId(@Param("requestId") UUID requestId);

    @Query("SELECT l FROM DecisionRequestTransaction l JOIN FETCH l.request WHERE l.transaction.id = :transactionId")
    List<DecisionRequestTransaction> findByTransactionId(@Param("transactionId") UUID transactionId);

    boolean existsByRequestIdAndTransactionId(UUID requestId, UUID transactionId);
}
