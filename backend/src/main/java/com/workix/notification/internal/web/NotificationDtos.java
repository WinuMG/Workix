package com.workix.notification.internal.web;

import com.workix.notification.internal.domain.Notification;
import com.workix.notification.internal.domain.NotificationTarget;
import com.workix.notification.internal.domain.NotificationType;
import com.workix.notification.internal.service.NotificationService.Preference;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Request and response bodies of the notification endpoints. */
final class NotificationDtos {

    private NotificationDtos() {
    }

    /** @param target the record to open */
    record NotificationResponse(UUID id, NotificationType type,
            @Schema(description = "About a Critical item; sent even when the type is turned off") boolean critical,
            String title, String message, Target target, Instant createdAt,
            @Schema(description = "Empty while unread") Instant readAt) {

        static NotificationResponse of(Notification notification) {
            return new NotificationResponse(notification.getId(), notification.getType(), notification.isCritical(),
                    notification.getTitle(), notification.getMessage(),
                    new Target(notification.getTargetType(), notification.getTargetId()),
                    notification.getCreatedAt(), notification.getReadAt());
        }
    }

    record Target(NotificationTarget type, UUID id) {
    }

    record UnreadCountResponse(long unread) {
    }

    record ReadAllRequest(
            @Schema(description = "Creation time of the newest notification the user saw. Newer ones stay unread. "
                    + "Empty: all of them") Instant upTo) {
    }

    record PreferenceDto(@NotNull NotificationType type,
            @Schema(description = "false: only notifications about Critical items, which cannot be turned off")
            @NotNull Boolean inApp,
            @Schema(description = "Whether this type is emailed. Leave it out to keep it as it is") Boolean email) {

        static PreferenceDto of(Preference preference) {
            return new PreferenceDto(preference.type(), preference.inApp(), preference.email());
        }
    }

    record PreferencesResponse(List<PreferenceDto> preferences) {

        static PreferencesResponse of(List<Preference> preferences) {
            return new PreferencesResponse(preferences.stream().map(PreferenceDto::of).toList());
        }
    }

    record PreferencesRequest(@NotEmpty List<@NotNull @Valid PreferenceDto> preferences) {

        List<Preference> choices() {
            return preferences.stream().map(choice -> new Preference(choice.type(), choice.inApp(), choice.email()))
                    .toList();
        }
    }
}
