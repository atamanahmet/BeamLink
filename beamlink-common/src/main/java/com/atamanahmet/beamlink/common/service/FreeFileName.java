package com.atamanahmet.beamlink.common.service;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Picks a file name that does not replace an existing file.
 */
public final class FreeFileName {

    private FreeFileName() {}

    /**
     * Returns the wanted path, or the first "name (n).ext" beside it that is not taken.
     */
    public static Path firstFree(Path wanted) {
        if (!Files.exists(wanted)) {
            return wanted;
        }
        String name = wanted.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        int number = 2;
        Path candidate;
        do {
            candidate = wanted.resolveSibling(stem + " (" + number++ + ")" + extension);
        } while (Files.exists(candidate));
        return candidate;
    }
}
