package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.common.service.FreeFileName;
import com.atamanahmet.beamlink.peer.config.StorageConfig;
import com.atamanahmet.beamlink.peer.domain.FileTransfer;
import com.atamanahmet.beamlink.peer.domain.enums.SettingKey;
import com.atamanahmet.beamlink.common.exception.InsufficientDiskSpaceException;
import com.atamanahmet.beamlink.common.exception.InvalidRequestException;
import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.stream.Stream;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class StorageService {

    static final String PARTIAL_DIR_NAME = ".beamlink-partial";

    private final StorageConfig storageConfig;
    private final SettingsService settingsService;

    @Getter
    private Path uploadsDir;

    @PostConstruct
    public void init() {
        this.uploadsDir = resolveUploadsDir();
        createDirectory(this.uploadsDir);
        ensurePartialDir();
    }

    public Path getLogsPath() {
        return storageConfig.getDefaultLogsDir().resolve("peer.log");
    }

    public void updateUploadsDir(Path newPath) {
        createDirectory(newPath);
        settingsService.set(SettingKey.STORAGE_UPLOAD_DIR, newPath.toString());
        this.uploadsDir = newPath;
        ensurePartialDir();
        log.info("Uploads directory updated to: {}", newPath);
    }

    private Path resolveUploadsDir() {
        return settingsService.get(SettingKey.STORAGE_UPLOAD_DIR)
                .map(Path::of)
                .orElseGet(() -> {
                    Path fallback = storageConfig.getDefaultUploadsDir();
                    log.warn("No upload directory configured in DB, using default: {}", fallback);
                    return fallback;
                });
    }

    /**
     * Hidden folder inside the upload directory for PARTIAL files.
     */
    public Path getPartialDir() {
        return uploadsDir.resolve(PARTIAL_DIR_NAME);
    }

    /**
     * Creates the hidden partial folder and marks it hidden on Windows.
     */
    public void ensurePartialDir() {
        Path dir = getPartialDir();
        createDirectory(dir);
        hideWindows(dir);
    }

    /**
     * Sets the Windows hidden attribute. No-op on other volumes.
     */
    private void hideWindows(Path dir) {
        try {
            Files.setAttribute(dir, "dos:hidden", true);
        } catch (UnsupportedOperationException | IOException e) {
            log.debug("Could not hide partial dir {}: {}", dir, e.getMessage());
        }
    }

    /**
     * Partial file of one transfer. Named by id so equal file names never share it.
     */
    public Path resolvePartialPath(UUID transferId, String fileName) {
        ensurePartialDir();
        String rule = TransferPath.segmentRule(fileName);
        if (rule != null) {
            throw new InvalidRequestException(TransferPath.DETAIL, rule);
        }
        return TransferPath.resolveSegment(getPartialDir(), transferId + ".part");
    }

    /**
     * Stored receive path when set, else the current hidden-folder path.
     */
    public Path storedPartialPath(FileTransfer transfer) {
        String stored = transfer.getFilePath();
        if (stored != null && !stored.isBlank()) {
            Path candidate = Path.of(stored).toAbsolutePath().normalize();
            Path partialRoot = getPartialDir().toAbsolutePath().normalize();
            if (!isPartialFromAnEarlierFolder(candidate, transfer.getTransferId())) {
                TransferPath.assertUnderRoot(partialRoot, candidate);
            }
            return candidate;
        }
        return resolvePartialPath(transfer.getTransferId(), transfer.getFileName());
    }

    /**
     * True for this transfer's own partial file in a download folder used before.
     */
    private static boolean isPartialFromAnEarlierFolder(Path candidate, UUID transferId) {
        Path folder = candidate.getParent();
        return folder != null
                && folder.endsWith(PARTIAL_DIR_NAME)
                && candidate.endsWith(transferId + ".part");
    }

    public void allocatePartialFile(Path path, long size) {
        try {
            Files.createDirectories(path.getParent());
            try (RandomAccessFile raf = new RandomAccessFile(path.toFile(), "rw")) {
                raf.setLength(size);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to allocate partial file: " + path, e);
        }
    }

    /**
     * Atomic same-volume rename. Never copies.
     */
    public synchronized void moveToFinalLocation(FileTransfer transfer) {
        Path partialFile = storedPartialPath(transfer);

        Path root = partialFile.getParent().getParent();

        Path finalPath;
        if (transfer.getRelativePath() != null && transfer.getDirectoryName() != null) {
            Path dirRoot = TransferPath.resolveSegment(root, transfer.getDirectoryName());
            finalPath = TransferPath.resolveRelative(dirRoot, transfer.getRelativePath());
        } else {
            finalPath = TransferPath.resolveSegment(root, transfer.getFileName());
        }

        try {
            Files.createDirectories(finalPath.getParent());
            Files.move(
                    partialFile, FreeFileName.firstFree(finalPath), StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            throw new IllegalStateException(
                    "Atomic move is not supported on this volume. Keep the upload directory on the same volume as the partial file.",
                    e);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to move completed file to upload directory", e);
        }
    }

    /**
     * Deletes the stored partial path for this row.
     */
    public void deletePartialFile(FileTransfer transfer) {
        Path path;
        try {
            path = storedPartialPath(transfer);
        } catch (InvalidRequestException e) {
            log.warn("Skipping partial delete for transfer {} rule={}",
                    transfer.getTransferId(), e.getCode());
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            log.warn("Could not delete partial file for: {}", transfer.getFileName());
        }
    }

    public int getFileCount() {
        File dir = new File(getUploadsDir().toString());
        File[] files = dir.listFiles();
        return files != null ? files.length : 0;
    }

    /**
     * Usable bytes on the upload directory volume.
     */
    public long usableBytes() {
        try {
            FileStore store = Files.getFileStore(uploadsDir);
            return store.getUsableSpace();
        } catch (IOException e) {
            log.warn("Unable to read usable space: {}", e.getMessage());
            return 0L;
        }
    }

    /**
     * Throws when free space on the receive volume is below requiredBytes.
     */
    public void checkDiskSpace(long requiredBytes) {
        long usable = usableBytes();
        if (usable < requiredBytes) {
            throw new InsufficientDiskSpaceException(
                    String.format("Insufficient disk space. Required: %d MB, Available: %d MB",
                            requiredBytes / (1024 * 1024),
                            usable / (1024 * 1024))
            );
        }
    }

    /**
     * True when the receive volume has enough free bytes.
     */
    public boolean checkDiskSpaceAvailable(long requiredBytes) {
        try {
            checkDiskSpace(requiredBytes);
            return true;
        } catch (InsufficientDiskSpaceException e) {
            log.warn("Disk space check failed: {}", e.getMessage());
            return false;
        }
    }

    public void createDirectory(Path path) {
        try {
            Files.createDirectories(path);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot create directory: " + path, e);
        }
    }

    /**
     * Deletes files inside the hidden partial folder.
     */
    public void clearTempContents() {
        Path partialDir = uploadsDir != null ? getPartialDir() : null;
        clearDirContents(partialDir);
    }

    /**
     * Deletes children of dir. Leaves the dir itself.
     */
    private void clearDirContents(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder())
                    .filter(p -> !p.equals(dir))
                    .forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (IOException e) {
                            log.warn("Could not delete temp path {}", p);
                        }
                    });
        } catch (IOException e) {
            log.warn("Could not clear dir {}: {}", dir, e.getMessage());
        }
    }

}
