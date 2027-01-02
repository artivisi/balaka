package com.artivisi.accountingfinance.service;

import com.artivisi.accountingfinance.entity.DataImportWindow;
import com.artivisi.accountingfinance.repository.DataImportWindowRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/**
 * Opens and closes the window in which uploaded archives are imported. The setup wizard and
 * the seed loaders call {@link DataImportService#importAllData(byte[])} directly and are not
 * subject to the window.
 */
@Service
@RequiredArgsConstructor
public class DataImportWindowService {

    public static final int MIN_MINUTES = 1;
    public static final int MAX_MINUTES = 240;

    private final DataImportWindowRepository repository;

    @Transactional(readOnly = true)
    public Optional<DataImportWindow> findOpen() {
        return openWindows(now()).stream().findFirst();
    }

    /**
     * @throws IllegalStateException when no window is open
     */
    @Transactional(readOnly = true)
    public DataImportWindow requireOpen() {
        return findOpen().orElseThrow(() -> new IllegalStateException(
                "Data import is closed. An administrator opens an import window at /settings/import."));
    }

    /**
     * Opens a window of {@code minutes} from now. A window that is still open is closed first,
     * so the new expiry replaces the old one.
     */
    @Transactional
    public DataImportWindow open(int minutes, String username) {
        if (minutes < MIN_MINUTES || minutes > MAX_MINUTES) {
            throw new IllegalArgumentException("Import window duration must be between "
                    + MIN_MINUTES + " and " + MAX_MINUTES + " minutes, got " + minutes);
        }
        LocalDateTime now = now();
        closeAll(openWindows(now), now, username);

        DataImportWindow window = new DataImportWindow();
        window.setOpenedBy(username);
        window.setOpenedAt(now);
        window.setExpiresAt(now.plusMinutes(minutes));
        return repository.save(window);
    }

    /**
     * @throws IllegalStateException when no window is open
     */
    @Transactional
    public void close(String username) {
        LocalDateTime now = now();
        List<DataImportWindow> open = openWindows(now);
        if (open.isEmpty()) {
            throw new IllegalStateException("No import window is open");
        }
        closeAll(open, now, username);
    }

    private List<DataImportWindow> openWindows(LocalDateTime now) {
        return repository.findByClosedAtIsNullAndExpiresAtAfterOrderByExpiresAtDesc(now);
    }

    private void closeAll(List<DataImportWindow> windows, LocalDateTime now, String username) {
        for (DataImportWindow window : windows) {
            window.setClosedAt(now);
            window.setClosedBy(username);
        }
        repository.saveAll(windows);
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneId.systemDefault());
    }
}
