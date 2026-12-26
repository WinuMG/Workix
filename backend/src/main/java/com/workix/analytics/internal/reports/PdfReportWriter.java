package com.workix.analytics.internal.reports;

import com.workix.analytics.internal.reports.ReportSource.Column;
import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.FontFactory;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.pdf.ColumnText;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfPageEventHelper;
import org.openpdf.text.pdf.PdfWriter;

import java.awt.Color;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.util.List;

/**
 * A report as PDF (US-12.4): A4 on its side, with what the report is about at the top, the column names repeated on
 * every page and page numbers. The table is written a part at a time, so a long report does not have to fit in memory.
 * <p>
 * The built-in fonts only know Western European letters. Anything else becomes a question mark here; the CSV file has
 * every character.
 */
final class PdfReportWriter implements ReportWriter {

    private static final int ROWS_AT_A_TIME = 200;
    private static final float MARGIN = 28;
    private static final Color HEADER = new Color(22, 60, 110);
    private static final Color STRIPE = new Color(244, 246, 249);
    private static final Color LINE = new Color(217, 221, 227);

    private static final Font TITLE = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16);
    private static final Font NOTE = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.DARK_GRAY);
    private static final Font COLUMN = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 7.5f, Color.WHITE);
    private static final Font CELL = FontFactory.getFont(FontFactory.HELVETICA, 7.5f);

    private final CharsetEncoder letters = Charset.forName("windows-1252").newEncoder();
    private final List<Column> columns;
    private final CellText text;
    private final Document document;
    private final PdfPTable table;
    private int rows;

    /** @param notes lines under the title: the period, the filters and when it was made */
    PdfReportWriter(OutputStream out, String title, List<String> notes, List<Column> columns, CellText text) {
        this.columns = columns;
        this.text = text;
        this.document = new Document(PageSize.A4.rotate(), MARGIN, MARGIN, MARGIN, MARGIN + 10);
        PdfWriter writer = PdfWriter.getInstance(document, out);
        writer.setPageEvent(new PageNumbers(title));
        document.addTitle(title);
        document.addCreator("Workix");
        document.open();
        document.add(new Paragraph(title, TITLE));
        notes.forEach(note -> document.add(new Paragraph(printable(note), NOTE)));

        this.table = new PdfPTable(columns.size());
        table.setWidthPercentage(100);
        table.setSpacingBefore(10);
        table.setWidths(columns.stream().mapToInt(Column::width).toArray());
        table.setHeaderRows(1);
        table.setComplete(false);
        columns.forEach(column -> table.addCell(cell(column.title(), COLUMN, column, HEADER)));
    }

    @Override
    public void row(List<Object> values) {
        Color background = rows % 2 == 1 ? STRIPE : null;
        for (int i = 0; i < columns.size(); i++) {
            table.addCell(cell(printable(text.of(values.get(i))), CELL, columns.get(i), background));
        }
        rows++;
        if (rows % ROWS_AT_A_TIME == 0) {
            // Writes what is there and forgets it; the header row stays for the next pages.
            document.add(table);
        }
    }

    @Override
    public void close() {
        table.setComplete(true);
        document.add(table);
        if (rows == 0) {
            document.add(new Paragraph("Nothing was recorded for this report.", NOTE));
        }
        document.close();
    }

    private static PdfPCell cell(String content, Font font, Column column, Color background) {
        PdfPCell cell = new PdfPCell(new Phrase(content, font));
        cell.setHorizontalAlignment(column.number() ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT);
        cell.setPadding(3.5f);
        cell.setBorderColor(LINE);
        cell.setBorderWidth(0.5f);
        cell.setBackgroundColor(background);
        return cell;
    }

    private String printable(String value) {
        if (letters.canEncode(value)) {
            return value;
        }
        StringBuilder result = new StringBuilder(value.length());
        value.codePoints().forEach(point -> {
            String character = Character.toString(point);
            result.append(letters.canEncode(character) ? character : "?");
        });
        return result.toString();
    }

    private static final class PageNumbers extends PdfPageEventHelper {

        private final String title;

        private PageNumbers(String title) {
            this.title = title;
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            ColumnText.showTextAligned(writer.getDirectContent(), Element.ALIGN_RIGHT,
                    new Phrase(title + ", page " + writer.getPageNumber(), NOTE), document.right(),
                    document.bottom() - 14, 0);
        }
    }
}
