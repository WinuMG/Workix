package com.workix.analytics.internal.reports;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** A report that was made, in a temporary file that is deleted when this is closed. */
record ReportFile(Path path, String name, ReportFormat format, long size, long rows) implements AutoCloseable {

    @Override
    public void close() throws IOException {
        Files.deleteIfExists(path);
    }
}
