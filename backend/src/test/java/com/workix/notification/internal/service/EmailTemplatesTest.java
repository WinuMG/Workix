package com.workix.notification.internal.service;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmailTemplatesTest {

    final EmailTemplates templates = new EmailTemplates(settings("https://workix.example.com/"));

    static EmailProperties settings(String appUrl) {
        return new EmailProperties(true, "workix@example.com", appUrl == null ? null : URI.create(appUrl),
                List.of(Duration.ofMinutes(1)), 50, Duration.ofMinutes(5), Duration.ofDays(30));
    }

    @Test
    void bothVersionsSayTheSameAndLinkToTheRecordAndThePreferences() {
        EmailTemplates.Body body = templates.render(new EmailContent("WO-000007 was assigned to you",
                "PRS-01 Main press, High priority.", List.of(), 0, "Open the work order", "/work-orders/7"), "Nimal");

        assertThat(body.text()).isEqualToNormalizingNewlines("""
                Hello Nimal,

                WO-000007 was assigned to you

                PRS-01 Main press, High priority.

                Open the work order: https://workix.example.com/work-orders/7

                --
                You get this email because of your role in Workix.
                Choose which emails you get: https://workix.example.com/notifications/preferences
                """);
        assertThat(body.html()).contains("Hello <span>Nimal</span>", ">WO-000007 was assigned to you</h1>",
                "PRS-01 Main press, High priority.", "href=\"https://workix.example.com/work-orders/7\"",
                "Open the work order", "href=\"https://workix.example.com/notifications/preferences\"")
                .doesNotContain("th:text", "th:if", "more.");
    }

    @Test
    void theDigestListsItsItemsAndSaysHowManyAreLeftOut() {
        EmailTemplates.Body body = templates.render(new EmailContent("3 maintenance orders are overdue", "See below.",
                List.of(new EmailContent.Item("WO-000001 Change the oil", "PRS-01. Due on 1 Nov 2026.", "/work-orders/1"),
                        new EmailContent.Item("WO-000002 Grease", "PRS-02. Due on 2 Nov 2026.", "/work-orders/2")),
                1, "Open the work orders", "/work-orders"), "Nimal");

        assertThat(body.text()).containsSubsequence("- WO-000001 Change the oil", "PRS-01. Due on 1 Nov 2026.",
                "https://workix.example.com/work-orders/1", "- WO-000002 Grease", "And 1 more.");
        assertThat(body.html()).containsSubsequence("href=\"https://workix.example.com/work-orders/1\"",
                "WO-000001 Change the oil", "WO-000002 Grease", "And <span>1</span> more.");
    }

    /** Equipment, part and person names are typed by users. */
    @Test
    void whatPeopleTypedIsNeverMarkup() {
        String typed = "<img src=x onerror=alert(1)> & [[${name}]]";
        EmailTemplates.Body body = templates.render(new EmailContent(typed, typed,
                List.of(new EmailContent.Item(typed, typed, "/x")), 0, "Open", "/x"), typed);
        assertThat(body.html()).doesNotContain("<img").contains("&lt;img src=x");
        assertThat(body.text()).contains(typed);
    }

    @Test
    void sendingNeedsASenderAndTheAddressOfTheApplication() {
        assertThatThrownBy(() -> settings(null)).hasMessageContaining("workix.email.app-url");
        assertThatThrownBy(() -> settings("/relative")).hasMessageContaining("workix.email.app-url");
        assertThatThrownBy(() -> new EmailProperties(true, " ", URI.create("https://x.example"), List.of(), 50,
                Duration.ofMinutes(5), Duration.ofDays(30))).hasMessageContaining("workix.email.from");
        assertThat(new EmailProperties(false, null, null, List.of(), 50, Duration.ofMinutes(5), Duration.ofDays(30))
                .enabled()).isFalse();
    }
}
