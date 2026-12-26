package com.workix.analytics.internal.reports;

import com.workix.analytics.ReportExportFinished;
import com.workix.analytics.ReportExportRequested;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.util.UUID;

/**
 * Makes the files that were requested in the background (US-12.4). The row of an export stays locked while its file
 * is made, so an event that is delivered twice makes one file.
 */
@Component
class ReportExporter {

    private static final Logger log = LoggerFactory.getLogger(ReportExporter.class);

    private final ReportExportRepository exports;
    private final ReportFileMaker files;
    private final ReportFileStore store;
    private final ReportProperties properties;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final TransactionTemplate transaction;

    ReportExporter(ReportExportRepository exports, ReportFileMaker files, ReportFileStore store,
            ReportProperties properties, ApplicationEventPublisher events, Clock clock,
            PlatformTransactionManager transactionManager) {
        this.exports = exports;
        this.files = files;
        this.store = store;
        this.properties = properties;
        this.events = events;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /**
     * Without a transaction of its own: a file that cannot be made rolls its transaction back, and that has to be
     * recorded in another one. The same report would most likely fail again, so the user is told instead of retrying.
     * Only when the application stops half way does the event registry send the request again.
     */
    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    void on(ReportExportRequested event) {
        try {
            transaction.executeWithoutResult(status -> make(event));
        } catch (RuntimeException e) {
            log.error("Report export {} failed", event.exportId(), e);
            transaction.executeWithoutResult(status -> exports.takePending(event.exportId())
                    .ifPresent(export -> fail(event.organizationId(), export)));
        }
    }

    private void make(ReportExportRequested event) {
        ReportExport pending = exports.takePending(event.exportId()).orElse(null);
        if (pending == null) {
            return;
        }
        try (ReportFile file = files.make(pending.request(), pending.getFormat())) {
            store.save(event.exportId(), file.path());
            // A long report clears the persistence context while it is read, so the export is loaded again.
            ReportExport export = exports.findById(event.exportId()).orElseThrow();
            export.ready(file, clock.instant(), properties.retention());
            publishFinished(event.organizationId(), export);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot delete a report file", e);
        }
    }

    /** Deletes expired files and gives up on exports that were never finished. */
    void cleanUp(UUID organizationId) {
        transaction.executeWithoutResult(status -> {
            exports.deleteExpired(clock.instant());
            exports.takeAbandoned(clock.instant().minus(properties.giveUpAfter()))
                    .forEach(export -> fail(organizationId, export));
        });
    }

    private void fail(UUID organizationId, ReportExport export) {
        export.failed(clock.instant(), properties.retention());
        publishFinished(organizationId, export);
    }

    private void publishFinished(UUID organizationId, ReportExport export) {
        events.publishEvent(new ReportExportFinished(UUID.randomUUID(), organizationId, export.getId(),
                export.getType().title(), export.getSummary(), export.getRequestedBy(), export.isReady()));
    }
}
