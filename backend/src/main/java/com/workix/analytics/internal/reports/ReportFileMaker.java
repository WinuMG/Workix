package com.workix.analytics.internal.reports;

import com.workix.organization.OrganizationSettingsLookup;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Makes the file of a report. It goes to a temporary file first, not straight to the browser: when something goes
 * wrong half way, the user gets an error instead of a file that looks complete.
 */
@Component
class ReportFileMaker {

    private final Map<ReportType, ReportSource> sources = new EnumMap<>(ReportType.class);
    private final OrganizationSettingsLookup settings;
    private final Clock clock;

    ReportFileMaker(List<ReportSource> sources, OrganizationSettingsLookup settings, Clock clock) {
        sources.forEach(source -> this.sources.put(source.type(), source));
        this.settings = settings;
        this.clock = clock;
    }

    long count(ReportRequest request) {
        return sources.get(request.type()).count(request.parameters());
    }

    /** Close the result when it is not needed any more. */
    @Transactional(propagation = Propagation.MANDATORY)
    public ReportFile make(ReportRequest request, ReportFormat format) {
        try {
            Path path = Files.createTempFile("workix-report-", "." + format.extension());
            try {
                long rows = write(request, format, path);
                return new ReportFile(path, fileName(request, format), format, Files.size(path), rows);
            } catch (IOException | RuntimeException e) {
                Files.deleteIfExists(path);
                throw e;
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write a report file", e);
        }
    }

    private long write(ReportRequest request, ReportFormat format, Path path) throws IOException {
        ReportSource source = sources.get(request.type());
        AtomicLong rows = new AtomicLong();
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(path));
                ReportWriter writer = writer(source, request, format, out)) {
            source.write(request.parameters(), row -> {
                try {
                    writer.row(row);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                rows.incrementAndGet();
            });
        }
        return rows.get();
    }

    private ReportWriter writer(ReportSource source, ReportRequest request, ReportFormat format, OutputStream out)
            throws IOException {
        ZoneId zone = settings.timeZone();
        CellText text = new CellText(zone);
        return switch (format) {
            case CSV -> new CsvReportWriter(out, source.columns(), text);
            case PDF -> new PdfReportWriter(out, request.type().title() + " report", List.of(
                    Character.toUpperCase(request.summary().charAt(0)) + request.summary().substring(1),
                    "Made on " + text.of(clock.instant()) + " (" + zone + ")"), source.columns(), text);
        };
    }

    /** For example {@code downtime_2026-10-01_2026-10-31.csv}. */
    private String fileName(ReportRequest request, ReportFormat format) {
        LocalDate from = request.parameters().from();
        LocalDate to = request.parameters().to();
        Instant now = clock.instant();
        String days = from != null && to != null ? from + "_" + to
                : LocalDate.ofInstant(now, settings.timeZone()).toString();
        return request.type().slug() + "_" + days + "." + format.extension();
    }
}
