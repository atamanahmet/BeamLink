package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.nexus.config.StorageConfig;
import com.atamanahmet.beamlink.nexus.domain.FileTransfer;
import com.atamanahmet.beamlink.nexus.domain.enums.SettingKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StorageServiceFinalLocationTest {

    @TempDir
    Path temp;

    private Path uploads;
    private StorageService storageService;

    @BeforeEach
    void setUp() {
        uploads = temp.resolve("uploads");
        SettingsService settings = mock(SettingsService.class);
        when(settings.get(SettingKey.STORAGE_UPLOAD_DIR)).thenReturn(Optional.of(uploads.toString()));
        storageService = new StorageService(mock(StorageConfig.class), settings);
        storageService.init();
    }

    @Test
    void shouldKeepAnExistingFileWithTheSameName() throws IOException {
        Files.writeString(uploads.resolve("a.txt"), "old");
        FileTransfer received = receivedFile("new");

        storageService.moveToFinalLocation(received);

        assertThat(uploads.resolve("a.txt")).hasContent("old");
        assertThat(uploads.resolve("a (2).txt")).hasContent("new");
    }

    @Test
    void shouldFinishInTheOldFolderWhenTheDownloadFolderChanged() throws IOException {
        FileTransfer received = receivedFile("data");
        storageService.updateUploadsDir(temp.resolve("other"));

        storageService.moveToFinalLocation(received);

        assertThat(uploads.resolve("a.txt")).hasContent("data");
    }

    /**
     * A receive row whose partial file is in the current download folder.
     */
    private FileTransfer receivedFile(String content) throws IOException {
        UUID id = UUID.randomUUID();
        Path partial = storageService.getPartialDir().resolve(id + ".part");
        Files.writeString(partial, content);
        return FileTransfer.initiate(
                id, UUID.randomUUID(), null, "a.txt", partial.toString(), content.length());
    }
}
