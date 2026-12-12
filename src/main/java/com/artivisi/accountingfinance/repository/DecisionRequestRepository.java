package com.artivisi.accountingfinance.repository;

import com.artivisi.accountingfinance.entity.DecisionRequest;
import com.artivisi.accountingfinance.enums.DecisionRequestStatus;
import com.artivisi.accountingfinance.enums.DecisionRequestType;
import com.artivisi.accountingfinance.enums.DecisionSubjectType;
import com.artivisi.accountingfinance.enums.DecisionVisibility;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface DecisionRequestRepository extends JpaRepository<DecisionRequest, UUID> {

    @Query("SELECT DISTINCT r FROM DecisionRequest r LEFT JOIN FETCH r.options WHERE r.id = :id")
    Optional<DecisionRequest> findWithOptions(@Param("id") UUID id);

    @Query("""
            SELECT r FROM DecisionRequest r
             WHERE r.visibility IN :visibilities
               AND (:status IS NULL OR r.status = :status)
               AND (:type IS NULL OR r.requestType = :type)
               AND (:subjectType IS NULL OR r.subjectType = :subjectType)
               AND (:subjectId IS NULL OR r.subjectId = :subjectId)
               AND (:subjectRef IS NULL OR r.subjectRef = :subjectRef)
             ORDER BY r.createdAt DESC""")
    Page<DecisionRequest> search(@Param("visibilities") Collection<DecisionVisibility> visibilities,
                                 @Param("status") DecisionRequestStatus status,
                                 @Param("type") DecisionRequestType type,
                                 @Param("subjectType") DecisionSubjectType subjectType,
                                 @Param("subjectId") UUID subjectId,
                                 @Param("subjectRef") String subjectRef,
                                 Pageable pageable);
}
