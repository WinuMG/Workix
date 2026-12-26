package com.workix.analytics.internal.reports;

import com.workix.analytics.internal.reports.ReportSource.Column;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PdfReportWriterTest {

    static final List<Column> COLUMNS = List.of(Column.text("Equipment", 3), Column.number("Hours", 1));

    /** The text of every page. */
    static List<String> pages(byte[] pdf) throws IOException {
        try (PdfReader reader = new PdfReader(pdf)) {
            PdfTextExtractor text = new PdfTextExtractor(reader);
            List<String> pages = new ArrayList<>();
            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                pages.add(text.getTextFromPage(page));
            }
            return pages;
        }
    }

    static List<String> pdf(int rows, String name) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfReportWriter writer = new PdfReportWriter(out, "Downtime report", List.of("1 Oct 2026 to 31 Oct 2026"),
                COLUMNS, CsvReportWriterTest.COLOMBO)) {
            for (int i = 1; i <= rows; i++) {
                writer.row(List.of(name + "[" + i + "]", i));
            }
        }
        return pages(out.toByteArray());
    }

    @Test
    void saysWhatItIsAbout() throws IOException {
        assertThat(pdf(2, "Press ")).singleElement().asString()
                .contains("Downtime report", "1 Oct 2026 to 31 Oct 2026", "Equipment", "Hours", "Press [1]", "Press [2]",
                        "page 1");
    }

    /** More rows than are written at a time: none is lost or repeated and every page has the column names. */
    @Test
    void aLongReportRepeatsTheColumnNames() throws IOException {
        List<String> pages = pdf(450, "Press ");

        assertThat(pages).hasSizeGreaterThan(5).allSatisfy(page -> assertThat(page).contains("Equipment", "Hours"));
        String everything = String.join("\n", pages);
        for (int i = 1; i <= 450; i++) {
            assertThat(everything.split("Press \\[" + i + "]", -1)).as("row %d", i).hasSize(2);
        }
        assertThat(pages.getLast()).contains("page " + pages.size());
    }

    @Test
    void anEmptyReportSaysSo() throws IOException {
        assertThat(pdf(0, "")).singleElement().asString().contains("Nothing was recorded for this report.");
    }

    @Test
    void lettersTheFontDoesNotHaveBecomeQuestionMarks() throws IOException {
        assertThat(pdf(1, "Café ප ")).singleElement().asString().contains("Café ? [1]");
    }
}
