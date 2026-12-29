package com.workix.notification.internal.service;

import com.workix.notification.internal.service.EmailDelivery.Outgoing;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/** Hands one email to the mail server ({@code spring.mail.*}). */
@Component
class SmtpMailer {

    private final JavaMailSender sender;
    private final EmailProperties properties;

    SmtpMailer(ObjectProvider<JavaMailSender> senders, EmailProperties properties) {
        this.sender = senders.getIfAvailable();
        this.properties = properties;
        if (properties.enabled() && sender == null) {
            throw new IllegalStateException("workix.email.enabled needs a mail server: set spring.mail.host");
        }
    }

    /** @throws org.springframework.mail.MailException when the mail server did not take it */
    void send(Outgoing email) {
        MimeMessage message = sender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(properties.from());
            helper.setTo(email.to());
            helper.setSubject(email.subject());
            helper.setText(email.text(), email.html());
            // Always the same for one email, so a repeated one can be recognized as the same.
            message.setHeader("Message-ID", "<" + email.id() + "@" + properties.appUrl().getHost() + ">");
            // Out-of-office replies are not wanted (RFC 3834).
            message.setHeader("Auto-Submitted", "auto-generated");
        } catch (MessagingException e) {
            throw new MailPreparationException(e);
        }
        sender.send(message);
    }
}
