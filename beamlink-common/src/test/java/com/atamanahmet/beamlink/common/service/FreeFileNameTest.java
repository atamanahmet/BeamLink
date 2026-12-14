package com.atamanahmet.beamlink.common.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class FreeFileNameTest {

    @TempDir
    Path folder;

    @Test
    void shouldKeepTheNameWhenItIsFree() {
        assertThat(FreeFileName.firstFree(folder.resolve("a.txt"))).isEqualTo(folder.resolve("a.txt"));
    }

    @ParameterizedTest
    @CsvSource({"a.txt, a (2).txt", "archive.tar.gz, archive.tar (2).gz", "notes, notes (2)", ".env, .env (2)"})
    void shouldNumberATakenName(String taken, String expected) throws IOException {
        Files.createFile(folder.resolve(taken));

        assertThat(FreeFileName.firstFree(folder.resolve(taken))).isEqualTo(folder.resolve(expected));
    }

    @Test
    void shouldCountUpUntilTheNameIsFree() throws IOException {
        Files.createFile(folder.resolve("a.txt"));
        Files.createFile(folder.resolve("a (2).txt"));

        assertThat(FreeFileName.firstFree(folder.resolve("a.txt"))).isEqualTo(folder.resolve("a (3).txt"));
    }
}
