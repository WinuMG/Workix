package com.workix.analytics.internal.reports;

import java.io.IOException;
import java.util.List;

/** Writes the rows of a report to a file. {@link #close()} finishes the file. */
interface ReportWriter extends AutoCloseable {

    void row(List<Object> values) throws IOException;

    @Override
    void close() throws IOException;
}
