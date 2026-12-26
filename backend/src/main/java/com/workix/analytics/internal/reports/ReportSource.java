package com.workix.analytics.internal.reports;

import java.util.List;
import java.util.function.Consumer;

/**
 * One report: its columns and its rows, whatever file they end up in. Runs in the organization's scope, but possibly
 * in the background, so without a current user.
 */
interface ReportSource {

    ReportType type();

    List<Column> columns();

    /** About how many rows there will be: decides whether someone can wait for the file. */
    long count(ReportParameters parameters);

    /**
     * Hands over the rows one by one, each with a value per column: text, a number, a day, a moment or {@code null}.
     * A report that can be long reads its period in parts, so it never has all of it in memory.
     */
    void write(ReportParameters parameters, Consumer<List<Object>> rows);

    /**
     * @param width  how wide the column is in the PDF, relative to the others
     * @param number aligned to the right
     */
    record Column(String title, int width, boolean number) {

        static Column text(String title, int width) {
            return new Column(title, width, false);
        }

        static Column number(String title, int width) {
            return new Column(title, width, true);
        }
    }
}
