package com.artivisi.accountingfinance.service;

import com.artivisi.accountingfinance.entity.PayrollDetail;
import com.artivisi.accountingfinance.enums.SelfTestLine;
import com.artivisi.accountingfinance.repository.PayrollDetailRepository;
import com.artivisi.accountingfinance.service.EvidenceQueryService.TransactionEvidence;
import com.artivisi.accountingfinance.service.SelfTestService.Trace;
import com.artivisi.accountingfinance.service.TaxAuditWorkspaceService.TraceView;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Tax audit workspace view of one self-test row (issue #51): trace rows with their evidence state and payroll runs. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TaxAuditTraceService {

    private final SelfTestService selfTestService;
    private final EvidenceQueryService evidenceQueryService;
    private final PayrollDetailRepository payrollDetailRepository;

    public TraceView trace(int year, SelfTestLine line, int month) {
        Trace trace = selfTestService.trace(year, line, month);
        Map<UUID, TransactionEvidence> evidence = new HashMap<>();
        for (TransactionEvidence e : evidenceQueryService.index(LocalDate.of(year, Month.JANUARY, 1), LocalDate.of(year, Month.DECEMBER, 31))) {
            evidence.put(e.transactionId(), e);
        }
        Map<UUID, TransactionEvidence> relevant = new LinkedHashMap<>();
        List<UUID> payrollDetailIds = new ArrayList<>();
        for (SelfTestService.TraceRow row : concat(trace.bookRows(), trace.taxRows())) {
            if (row.transactionId() != null && evidence.containsKey(row.transactionId())) {
                relevant.put(row.transactionId(), evidence.get(row.transactionId()));
            }
            if (SelfTestService.SOURCE_PAYROLL_DETAIL.equals(row.source())) {
                payrollDetailIds.add(row.referenceId());
            }
        }
        Map<UUID, UUID> runs = new HashMap<>();
        for (PayrollDetail d : payrollDetailRepository.findAllById(payrollDetailIds)) {
            runs.put(d.getId(), d.getPayrollRun().getId());
        }
        return new TraceView(trace, relevant, runs);
    }

    private static <T> List<T> concat(List<T> a, List<T> b) {
        List<T> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
    }
}
