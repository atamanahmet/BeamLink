package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.nexus.config.StorageConfig;
import com.atamanahmet.beamlink.nexus.domain.FileTransfer;
import com.atamanahmet.beamlink.nexus.domain.enums.SettingKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StorageServicePartialPathGuardTest {

    @TempDir
    Path temp;

    private Path outsideFile;
    private StorageService storageService;

    @BeforeEach
    void setUp() throws Exception {
        Path uploads = temp.resolve("uploads");
        Path outsideDir = temp.resolve("outside");
        Files.createDirectories(outsideDir);
        outsideFile = outsideDir.resolve("source.bin");
        Files.writeString(outsideFile, "keep-me", StandardCharsets.UTF_8);

        SettingsService settings = mock(SettingsService.class);
        when(settings.get(SettingKey.STORAGE_UPLOAD_DIR)).thenReturn(Optional.of(uploads.toString()));
        StorageConfig storageConfig = mock(StorageConfig.class);
        when(storageConfig.getDefaultUploadsDir()).thenReturn(uploads);
        storageService = new StorageService(storageConfig, settings);
        storageService.init();
    }

    @Test
    void deletePartialFileKeepsFileOutsidePartialDir() throws Exception {
        FileTransfer row = FileTransfer.initiate(
                UUID.randomUUID(), UUID.randomUUID(), null, "source.bin", outsideFile.toString(), 1L);

        storageService.deletePartialFile(row);

        assertThat(outsideFile).exists();
        assertThat(Files.readString(outsideFile)).isEqualTo("keep-me");
    }

    @Test
    void deletePartialFileDeletesFileInsidePartialDir() throws Exception {
        Path inside = storageService.getPartialDir().resolve("inside.bin.part");
        Files.writeString(inside, "partial-gone", StandardCharsets.UTF_8);
        FileTransfer row = FileTransfer.initiate(
                UUID.randomUUID(), UUID.randomUUID(), null, "inside.bin", inside.toString(), 1L);

        storageService.deletePartialFile(row);

        assertThat(inside).doesNotExist();
    }

    @Test
    void deletePartialFileKeepsFileReachedWithDotDotFromPartialDir() throws Exception {
        Path escapePath = storageService.getPartialDir()
                .resolve("..")
                .resolve("..")
                .resolve("outside")
                .resolve("source.bin");
        FileTransfer row = FileTransfer.initiate(
                UUID.randomUUID(), UUID.randomUUID(), null, "source.bin", escapePath.toString(), 1L);

        storageService.deletePartialFile(row);

        assertThat(outsideFile).exists();
        assertThat(Files.readString(outsideFile)).isEqualTo("keep-me");
    }

    @Test
    void deletePartialFileKeepsPartialDirItself() throws Exception {
        Path partialDir = storageService.getPartialDir();
        assertThat(partialDir).isDirectory();
        assertThat(Files.list(partialDir).findAny()).isEmpty();

        FileTransfer row = FileTransfer.initiate(
                UUID.randomUUID(), UUID.randomUUID(), null, "dir", partialDir.toString(), 1L);

        storageService.deletePartialFile(row);

        assertThat(partialDir).isDirectory();
    }
}
