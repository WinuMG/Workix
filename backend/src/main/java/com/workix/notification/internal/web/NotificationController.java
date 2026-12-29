package com.workix.notification.internal.web;

import com.workix.notification.internal.service.NotificationService;
import com.workix.notification.internal.web.NotificationDtos.NotificationResponse;
import com.workix.notification.internal.web.NotificationDtos.PreferencesRequest;
import com.workix.notification.internal.web.NotificationDtos.PreferencesResponse;
import com.workix.notification.internal.web.NotificationDtos.ReadAllRequest;
import com.workix.notification.internal.web.NotificationDtos.UnreadCountResponse;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * The logged-in user's own notifications (US-11.1). No permission is needed beyond being logged in: every role gets
 * notifications, and every query is limited to the caller's own.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/notifications")
@Tag(name = "Notifications", description = "The logged-in user's notifications (US-11.1) and what they are "
        + "emailed (US-11.2)")
class NotificationController {

    private final NotificationService notifications;

    NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    @Operation(summary = "List my notifications", description = "Newest first.")
    PageResponse<NotificationResponse> list(@RequestParam(defaultValue = "false") boolean unreadOnly,
            @ParameterObject Pageable pageable) {
        return PageResponse.of(notifications.list(unreadOnly, pageable), NotificationResponse::of);
    }

    @GetMapping("/unread-count")
    @Operation(summary = "How many of my notifications are unread", description = "The bell asks every 30 seconds.")
    UnreadCountResponse unreadCount() {
        return new UnreadCountResponse(notifications.unreadCount());
    }

    @PostMapping("/{id}/read")
    @Operation(summary = "Mark one as read", description = "Reading it again changes nothing.")
    NotificationResponse markRead(@PathVariable UUID id) {
        return NotificationResponse.of(notifications.markRead(id));
    }

    @PostMapping("/read-all")
    @Operation(summary = "Mark all as read", description = "Answers with how many are still unread: those that "
            + "arrived after upTo.")
    UnreadCountResponse markAllRead(@Valid @RequestBody ReadAllRequest request) {
        notifications.markAllRead(request.upTo());
        return new UnreadCountResponse(notifications.unreadCount());
    }

    @GetMapping("/preferences")
    @Operation(summary = "Which types I get in the app and by email", description = "The types that can concern the "
            + "caller. In the app, notifications about Critical items are always sent.")
    PreferencesResponse preferences() {
        return PreferencesResponse.of(notifications.preferences());
    }

    @PutMapping("/preferences")
    @Operation(summary = "Turn types on or off", description = "Types that are left out stay as they are.")
    PreferencesResponse savePreferences(@Valid @RequestBody PreferencesRequest request) {
        return PreferencesResponse.of(notifications.savePreferences(request.choices()));
    }
}
