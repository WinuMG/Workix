package com.workix.notification.internal.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.time.Duration;
import java.util.List;

/**
 * Settings under {@code workix.email} (US-11.2). The mail server itself is configured with {@code spring.mail.*}.
 *
 * @param enabled     {@code false}: nothing is emailed and nothing is kept for later
 * @param from        the sender's address
 * @param appUrl      where people open Workix, for the links in the emails
 * @param retryWaits  how long to wait before each retry, so their number is the number of retries
 * @param batchSize   emails per organization and run at most
 * @param maxDuration a run stops starting new emails after this long; must be well below the job's lock
 * @param retention   finished emails are deleted after this long
 */
@ConfigurationProperties("workix.email")
record EmailProperties(
        @DefaultValue("false") boolean enabled,
        String from,
        URI appUrl,
        @DefaultValue({"1m", "5m", "15m", "1h", "4h"}) List<Duration> retryWaits,
        @DefaultValue("50") int batchSize,
        @DefaultValue("5m") Duration maxDuration,
        @DefaultValue("30d") Duration retention) {

    EmailProperties {
        if (enabled && (from == null || from.isBlank())) {
            throw new IllegalArgumentException("workix.email.from is needed to send emails");
        }
        if (enabled && (appUrl == null || !appUrl.isAbsolute())) {
            throw new IllegalArgumentException("workix.email.app-url must be the address people open Workix at");
        }
        if (retryWaits.stream().anyMatch(wait -> wait.isZero() || wait.isNegative()) || batchSize < 1) {
            throw new IllegalArgumentException("workix.email.retry-waits and batch-size must be positive");
        }
    }

    /** The full address of a page, for example of {@code /work-orders/…}. */
    String link(String path) {
        String base = appUrl.toString();
        return (base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + path;
    }
}
