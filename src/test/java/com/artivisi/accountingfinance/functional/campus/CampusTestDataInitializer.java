package com.artivisi.accountingfinance.functional.campus;

import com.artivisi.accountingfinance.functional.util.TestCompany;
import com.artivisi.accountingfinance.repository.CompanyConfigRepository;
import com.artivisi.accountingfinance.service.DataImportService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Profile;

import jakarta.annotation.PostConstruct;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Test configuration specific to Campus (Education) industry tests.
 * Imports campus seed data and test master data using DataImportService.
 *
 * This initializer is scoped to campus industry tests only.
 */
@TestConfiguration
@Profile("functional")
@RequiredArgsConstructor
@Slf4j
public class CampusTestDataInitializer {

    private final DataImportService dataImportService;
    private final CompanyConfigRepository companyConfigRepository;

    @PostConstruct
    public void importCampusTestData() {
        try {
            // Step 1: Import Campus industry seed pack (COA, Templates, Salary, Tax Deadlines, Asset Categories)
            log.info("Importing Campus industry seed data...");
            byte[] seedZip = createZipFromDirectory("industry-seed/campus/seed-data");
            TestCompany.create(companyConfigRepository);
            DataImportService.ImportResult seedResult = dataImportService.importAllData(seedZip);
            log.info("Campus seed imported: {} records in {}ms",
                seedResult.totalRecords(), seedResult.durationMs());

            // Step 2: Import campus test master data (Company Config, Fiscal Periods, Employees, July 2024 transactions)
            log.info("Importing campus test master data...");
            byte[] testDataZip = createZipFromTestData("src/test/resources/testdata/campus");
            DataImportService.ImportResult testResult = dataImportService.importAllData(testDataZip);
            log.info("Campus test master data imported: {} records in {}ms",
                testResult.totalRecords(), testResult.durationMs());

        } catch (Exception e) {
            log.error("Failed to import campus test data", e);
            throw new RuntimeException("Campus test data initialization failed", e);
        }
    }

    private byte[] createZipFromTestData(String testDataDir) throws IOException {
        Path testDir = Paths.get(testDataDir).toAbsolutePath();

        if (!Files.exists(testDir)) {
            throw new IOException("Test data directory not found: " + testDir);
        }

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            // Map test CSV files to expected import format
            addTestFileToZip(zos, testDir, "company-config.csv", "01_company_config.csv");
            addTestFileToZip(zos, testDir, "fiscal-periods.csv", "11_fiscal_periods.csv");
            addTestFileToZip(zos, testDir, "employees.csv", "15_employees.csv");
            addTestFileToZip(zos, testDir, "financial-transactions.csv", "18_transactions.csv");
            addTestFileToZip(zos, testDir, "financial-journal-entries.csv", "20_journal_entries.csv");
        }

        return baos.toByteArray();
    }

    private void addTestFileToZip(ZipOutputStream zos, Path testDir, String sourceFile, String zipEntry) throws IOException {
        Path filePath = testDir.resolve(sourceFile);
        if (!Files.exists(filePath)) {
            throw new IOException("Campus test data file not found: " + filePath);
        }
        zos.putNextEntry(new ZipEntry(zipEntry));
        Files.copy(filePath, zos);
        zos.closeEntry();
    }

    private byte[] createZipFromDirectory(String dirPath) throws IOException {
        Path seedDir = Paths.get(dirPath).toAbsolutePath();

        if (!Files.exists(seedDir)) {
            throw new IOException("Seed data directory not found: " + seedDir);
        }

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            Files.walk(seedDir)
                .filter(path -> !Files.isDirectory(path))
                .forEach(path -> {
                    try {
                        Path relativePath = seedDir.relativize(path);
                        ZipEntry entry = new ZipEntry(relativePath.toString().replace('\\', '/'));
                        zos.putNextEntry(entry);
                        Files.copy(path, zos);
                        zos.closeEntry();
                    } catch (IOException e) {
                        throw new RuntimeException("Failed to zip file: " + path, e);
                    }
                });
        }

        return baos.toByteArray();
    }
}
