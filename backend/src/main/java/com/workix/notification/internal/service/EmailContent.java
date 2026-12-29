package com.workix.notification.internal.service;

import java.util.List;

/**
 * What an email says, the same for every recipient. The templates {@code email/message.html} and
 * {@code email/message.txt} lay it out.
 *
 * @param title     also the subject
 * @param message   one or two sentences
 * @param items     a list under the message; empty for most emails
 * @param more      how many items were left out
 * @param linkLabel what the button says
 * @param linkPath  the page it opens
 */
record EmailContent(String title, String message, List<Item> items, int more, String linkLabel, String linkPath) {

    EmailContent {
        items = List.copyOf(items);
    }

    record Item(String title, String detail, String linkPath) {
    }
}
