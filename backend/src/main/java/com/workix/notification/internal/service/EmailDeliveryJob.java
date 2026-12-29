package com.workix.notification.internal.service;

import com.workix.organization.OrganizationDirectory;
import com.workix.shared.tenant.OrganizationJobs;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.mail.MailException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;

/**
 * Sends the waiting emails every few seconds (US-11.2, sub-task 11.2.1), so nobody's request waits for the mail
 * server. An email that fails is planned again by {@link EmailDelivery}. When the application stops between sending an
 * email and noting it, that email is sent a second time; losing one would be worse.
 */
@Component
class EmailDeliveryJob {

    static final String LOCK_NAME = "email-delivery";
    static final String CLEANUP_LOCK_NAME = "email-cleanup";

    private final OrganizationDirectory organizations;
    private final EmailDelivery delivery;
    private final SmtpMailer mailer;
    private final EmailProperties properties;

    EmailDeliveryJob(OrganizationDirectory organizations, EmailDelivery delivery, SmtpMailer mailer,
            EmailProperties properties) {
        this.organizations = organizations;
        this.delivery = delivery;
        this.mailer = mailer;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${workix.email.interval:15s}", initialDelayString = "${workix.email.interval:15s}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "PT15M", lockAtLeastFor = "PT5S")
    public void sendWaitingEmails() {
        if (!properties.enabled()) {
            return;
        }
        long started = System.nanoTime();
        OrganizationJobs.forEach(LOCK_NAME, organizations.organizationIds(), organizationId -> {
            for (UUID id : delivery.due()) {
                if (Duration.ofNanos(System.nanoTime() - started).compareTo(properties.maxDuration()) > 0) {
                    return;
                }
                delivery.prepare(id).ifPresent(this::send);
            }
        });
    }

    private void send(EmailDelivery.Outgoing email) {
        try {
            mailer.send(email);
        } catch (MailException e) {
            delivery.failed(email.id(), e);
            return;
        }
        delivery.sent(email.id());
    }

    @Scheduled(cron = "${workix.email.cleanup.cron:0 50 3 * * *}")
    @SchedulerLock(name = CLEANUP_LOCK_NAME, lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    public void deleteOldEmails() {
        OrganizationJobs.forEach(CLEANUP_LOCK_NAME, organizations.organizationIds(),
                organizationId -> delivery.deleteOld());
    }
}
