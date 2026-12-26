package com.workix.analytics.internal.reports;

import com.workix.analytics.AnalyticsErrorCode;
import com.workix.analytics.ReportExportRequested;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.NotFoundException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Locale;
import java.util.UUID;

/**
 * What users do with report files (US-12.3, US-12.4): download one right away, or ask for one that is made in the
 * background and collect it later. Exports are personal: nobody else sees them.
 */
@Service
public class ReportService {

    private final ReportRequests requests;
    private final ReportFileMaker files;
    private final ReportExportRepository exports;
    private final ReportProperties properties;
    private final CurrentUserProvider currentUser;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    ReportService(ReportRequests requests, ReportFileMaker files, ReportExportRepository exports,
            ReportProperties properties, CurrentUserProvider currentUser, ApplicationEventPublisher events,
            Clock clock) {
        this.requests = requests;
        this.files = files;
        this.exports = exports;
        this.properties = properties;
        this.currentUser = currentUser;
        this.events = events;
        this.clock = clock;
    }

    /**
     * Makes a report while the user waits. Close the result after sending it.
     *
     * @throws BusinessRuleException {@code REPORT_TOO_LARGE} above the limit, before anything is made
     */
    @Transactional(readOnly = true)
    public ReportFile make(ReportType type, ReportParameters parameters, ReportFormat format) {
        ReportRequest request = requests.check(type, parameters);
        long rows = files.count(request);
        if (rows > properties.synchronousRowLimit()) {
            throw new BusinessRuleException(AnalyticsErrorCode.REPORT_TOO_LARGE, String.format(Locale.ENGLISH,
                    "This report has %,d rows. A report with more than %,d rows is prepared in the background.",
                    rows, properties.synchronousRowLimit()));
        }
        return files.make(request, format);
    }

    /**
     * Asks for a file that is made in the background, of any size.
     *
     * @throws BusinessRuleException {@code TOO_MANY_EXPORTS}
     */
    @Transactional
    public ReportExport request(ReportType type, ReportParameters parameters, ReportFormat format) {
        CurrentUser user = currentUser.require();
        ReportRequest request = requests.check(type, parameters);
        if (exports.countPending(user.userId()) >= properties.maxPending()) {
            throw new BusinessRuleException(AnalyticsErrorCode.TOO_MANY_EXPORTS, "You are already waiting for "
                    + properties.maxPending() + " files. Try again when one of them is ready.");
        }
        ReportExport export = exports.saveAndFlush(
                new ReportExport(request, format, user.userId(), clock.instant()));
        events.publishEvent(new ReportExportRequested(UUID.randomUUID(), user.organizationId(), export.getId(),
                type.title(), format.name(), user.userId()));
        return export;
    }

    /** The current user's exports, newest first. */
    @Transactional(readOnly = true)
    public Page<ReportExport> exports(Pageable pageable) {
        return exports.findOwn(currentUser.require().userId(),
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
    }

    /** @throws NotFoundException also for an export someone else asked for */
    @Transactional(readOnly = true)
    public ReportExport export(UUID id) {
        return exports.findByIdAndRequestedBy(id, currentUser.require().userId())
                .orElseThrow(() -> NotFoundException.of("Report export", id));
    }

    /** @throws BusinessRuleException {@code EXPORT_NOT_READY} */
    @Transactional(readOnly = true)
    public ReportExport readyExport(UUID id) {
        ReportExport export = export(id);
        if (!export.isReady()) {
            throw new BusinessRuleException(AnalyticsErrorCode.EXPORT_NOT_READY, export.isPending()
                    ? "The file is not ready yet." : "The file could not be made. Request it again.");
        }
        return export;
    }
}
