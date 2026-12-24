package com.artivisi.accountingfinance.functional.util;

import com.artivisi.accountingfinance.entity.CompanyConfig;
import com.artivisi.accountingfinance.repository.CompanyConfigRepository;

/**
 * The industry seed packs carry industry and posting accounts only, and their import refuses to run
 * without a company row. In the application the setup wizard creates that row; test initializers
 * call this before importing a pack.
 */
public final class TestCompany {

    public static final String NAME = "PT Uji Awal";

    private TestCompany() {
    }

    public static void create(CompanyConfigRepository repository) {
        if (repository.findFirst().isPresent()) {
            return;
        }
        CompanyConfig company = new CompanyConfig();
        company.setCompanyName(NAME);
        repository.save(company);
    }
}
