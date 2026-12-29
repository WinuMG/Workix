package com.workix.notification.internal.service;

import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.notification.internal.domain.NotificationEmail;
import com.workix.notification.internal.domain.NotificationEmailRepository;
import com.workix.notification.internal.domain.NotificationPreference;
import com.workix.notification.internal.domain.NotificationPreferenceRepository;
import com.workix.notification.internal.domain.NotificationType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Keeps the emails that {@link EmailDeliveryJob} sends (US-11.2, sub-task 11.2.1). They are written in the caller's
 * transaction, so an email exists exactly when its notification does. Adding the same event again adds nothing for
 * people who already have it.
 */
@Component
class EmailOutbox {

    private final NotificationEmailRepository emails;
    private final NotificationPreferenceRepository preferences;
    private final UserDirectory users;
    private final EmailTemplates templates;
    private final EmailProperties properties;
    private final Clock clock;

    EmailOutbox(NotificationEmailRepository emails, NotificationPreferenceRepository preferences,
            UserDirectory users, EmailTemplates templates, EmailProperties properties, Clock clock) {
        this.emails = emails;
        this.preferences = preferences;
        this.users = users;
        this.templates = templates;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Emails the recipients who want this type by email; unlike in the app, about Critical items too (FR-11).
     *
     * @param recipientIds active users of the current organization
     * @return how many emails were added
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int add(NotificationType type, UUID sourceEventId, EmailContent content, Collection<UUID> recipientIds) {
        if (!properties.enabled() || recipientIds.isEmpty()) {
            return 0;
        }
        Map<UUID, NotificationPreference> choices = preferences.findByTypeAndUserIdIn(type, recipientIds).stream()
                .collect(Collectors.toMap(NotificationPreference::getUserId, Function.identity()));
        Set<UUID> recipients = new LinkedHashSet<>(recipientIds);
        recipients.removeIf(id -> choices.containsKey(id) ? !choices.get(id).isEmailEnabled() : !type.emailByDefault());
        if (recipients.isEmpty()) {
            return 0;
        }
        recipients.removeAll(emails.findRecipients(sourceEventId, type));
        Map<UUID, UserSummary> people = users.findUsers(recipients);
        List<NotificationEmail> added = recipients.stream().filter(people::containsKey).map(id -> {
            EmailTemplates.Body body = templates.render(content, people.get(id).fullName());
            return new NotificationEmail(id, type, sourceEventId, content.title(), body.text(), body.html(),
                    clock.instant());
        }).toList();
        emails.saveAllAndFlush(added);
        return added.size();
    }
}
