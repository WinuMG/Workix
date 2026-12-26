package com.workix.analytics.internal.reports;

import com.workix.analytics.internal.reports.ReportSource.Column;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CsvReportWriterTest {

    static final CellText COLOMBO = new CellText(ZoneId.of("Asia/Colombo"));

    @SafeVarargs
    static String csv(List<Column> columns, List<Object>... rows) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (CsvReportWriter writer = new CsvReportWriter(out, columns, COLOMBO)) {
            for (List<Object> row : rows) {
                writer.row(row);
            }
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    @Test
    void writesTheColumnNamesAndThenTheRows() throws IOException {
        String csv = csv(List.of(Column.text("Date", 1), Column.text("Due", 1), Column.number("Hours", 1),
                        Column.text("Notes", 1)),
                Arrays.asList(Instant.parse("2026-11-01T20:00:00Z"), LocalDate.of(2026, 11, 5),
                        new BigDecimal("4.50"), null));

        // The byte order mark tells Excel that it is UTF-8; moments are the factory's, 5:30 ahead of UTC.
        assertThat(csv).isEqualTo("\uFEFFDate,Due,Hours,Notes\r\n2026-11-02 01:30,2026-11-05,4.50,\r\n");
    }

    @Test
    void quotesWhatWouldBreakALine() throws IOException {
        assertThat(csv(List.of(Column.text("Notes", 1)), List.of("Seal \"A\", worn\nReplace")))
                .endsWith("\r\n\"Seal \"\"A\"\", worn\nReplace\"\r\n");
    }

    @Test
    void keepsLettersOfEveryLanguage() throws IOException {
        assertThat(csv(List.of(Column.text("Name", 1)), List.of("මුද්‍රණ යන්ත්‍රය"))).contains("මුද්‍රණ යන්ත්‍රය");
    }

    /** CSV injection: text someone typed must not run as a formula when the file is opened. */
    @Test
    void textThatLooksLikeAFormulaIsMadePlainText() throws IOException {
        List<Column> column = List.of(Column.text("Value", 1));
        for (String formula : List.of("=HYPERLINK(1)", "+1", "-1", "@SUM(1)", "\t=1")) {
            assertThat(csv(column, List.of(formula))).as(formula).contains("'" + formula);
        }
        assertThat(csv(column, List.of("1=1"))).doesNotContain("'");
        // A number is a number, also below zero.
        assertThat(csv(column, List.of(new BigDecimal("-4.000")))).endsWith("\r\n-4.000\r\n");
    }
}
