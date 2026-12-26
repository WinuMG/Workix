package com.workix.analytics.internal.reports;

import com.workix.analytics.internal.reports.ReportSource.Column;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * A report as CSV (US-12.3): RFC 4180, a line with the column names and then the rows, nothing else, so other programs
 * can read it. UTF-8 with a byte order mark, because Excel otherwise takes the text for its own local encoding.
 */
final class CsvReportWriter implements ReportWriter {

    private static final char BYTE_ORDER_MARK = '\uFEFF';

    /** A cell that starts with one of these is a formula to a spreadsheet. */
    private static final String FORMULA_STARTS = "=+-@\t\r";

    private final CSVPrinter csv;
    private final CellText text;

    CsvReportWriter(OutputStream out, List<Column> columns, CellText text) throws IOException {
        Writer writer = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
        writer.write(BYTE_ORDER_MARK);
        this.csv = new CSVPrinter(writer, CSVFormat.RFC4180);
        this.text = text;
        csv.printRecord(columns.stream().map(Column::title).toList());
    }

    @Override
    public void row(List<Object> values) throws IOException {
        List<String> cells = new ArrayList<>(values.size());
        for (Object value : values) {
            String cell = text.of(value);
            cells.add(value instanceof String ? harmless(cell) : cell);
        }
        csv.printRecord(cells);
    }

    /**
     * Text people typed, for example the symptoms of a breakdown, must not run as a formula on the computer of
     * whoever opens the file (CSV injection): an apostrophe makes it plain text.
     */
    private static String harmless(String cell) {
        return !cell.isEmpty() && FORMULA_STARTS.indexOf(cell.charAt(0)) >= 0 ? "'" + cell : cell;
    }

    @Override
    public void close() throws IOException {
        csv.close(true);
    }
}
