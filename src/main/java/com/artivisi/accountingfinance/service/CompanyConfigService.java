package com.artivisi.accountingfinance.service;

import com.artivisi.accountingfinance.entity.ChartOfAccount;
import com.artivisi.accountingfinance.entity.CompanyConfig;
import com.artivisi.accountingfinance.exception.MissingConfigurationException;
import com.artivisi.accountingfinance.repository.CompanyConfigRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CompanyConfigService {

    private final CompanyConfigRepository companyConfigRepository;

    public Optional<CompanyConfig> find() {
        return companyConfigRepository.findFirst();
    }

    /**
     * The company row. It is created by the setup wizard, by the company settings form, or by an
     * import that carries company_name; nothing creates it implicitly.
     */
    public CompanyConfig getConfig() {
        return loadConfig();
    }

    private CompanyConfig loadConfig() {
        return companyConfigRepository.findFirst()
                .orElseThrow(() -> new MissingConfigurationException(
                        "Data perusahaan belum diisi. Isi di Pengaturan > Perusahaan."));
    }

    @Transactional
    public CompanyConfig create(CompanyConfig config) {
        if (companyConfigRepository.findFirst().isPresent()) {
            throw new IllegalStateException("Data perusahaan sudah ada");
        }
        if (config.getCompanyName() == null || config.getCompanyName().isBlank()) {
            throw new IllegalArgumentException("Nama perusahaan wajib diisi");
        }
        return companyConfigRepository.save(config);
    }

    public ChartOfAccount requireReceivableAccount() {
        ChartOfAccount account = loadConfig().getReceivableAccount();
        if (account == null) {
            throw new MissingConfigurationException(
                    "Akun Piutang Usaha belum dikonfigurasi di Pengaturan Perusahaan");
        }
        return account;
    }

    public ChartOfAccount requirePayableAccount() {
        ChartOfAccount account = loadConfig().getPayableAccount();
        if (account == null) {
            throw new MissingConfigurationException(
                    "Akun Hutang Usaha belum dikonfigurasi di Pengaturan Perusahaan");
        }
        return account;
    }

    public CompanyConfig findById(UUID id) {
        return companyConfigRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Company config not found with id: " + id));
    }

    @Transactional
    public CompanyConfig save(CompanyConfig config) {
        return companyConfigRepository.save(config);
    }

    /** Evidence at posting (issue #51): null turns the check off. */
    @Transactional
    public CompanyConfig setEvidenceRequiredFrom(java.time.LocalDate from) {
        CompanyConfig config = companyConfigRepository.findFirst()
                .orElseThrow(() -> new IllegalStateException("Konfigurasi perusahaan belum ada"));
        config.setEvidenceRequiredFrom(from);
        return companyConfigRepository.save(config);
    }

    @Transactional
    public CompanyConfig update(CompanyConfig updatedConfig) {
        CompanyConfig existing = loadConfig();

        existing.setCompanyName(updatedConfig.getCompanyName());
        existing.setCompanyAddress(updatedConfig.getCompanyAddress());
        existing.setCompanyPhone(updatedConfig.getCompanyPhone());
        existing.setCompanyEmail(updatedConfig.getCompanyEmail());
        existing.setTaxId(updatedConfig.getTaxId());
        existing.setNpwp(updatedConfig.getNpwp());
        existing.setNitku(updatedConfig.getNitku());
        existing.setFiscalYearStartMonth(updatedConfig.getFiscalYearStartMonth());
        existing.setCurrencyCode(updatedConfig.getCurrencyCode());
        existing.setSigningOfficerName(updatedConfig.getSigningOfficerName());
        existing.setSigningOfficerTitle(updatedConfig.getSigningOfficerTitle());
        existing.setIndustry(updatedConfig.getIndustry());
        existing.setReceivableAccount(updatedConfig.getReceivableAccount());
        existing.setPayableAccount(updatedConfig.getPayableAccount());
        existing.setOutputTaxAccount(updatedConfig.getOutputTaxAccount());
        existing.setInputTaxAccount(updatedConfig.getInputTaxAccount());

        return companyConfigRepository.save(existing);
    }
}
