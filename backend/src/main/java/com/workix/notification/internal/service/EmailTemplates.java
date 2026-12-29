package com.workix.notification.internal.service;

import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Turns an {@link EmailContent} into an HTML email and its plain-text version. Thymeleaf escapes the names people
 * typed, so nobody can put markup into somebody else's email.
 */
@Component
class EmailTemplates {

    static final String PREFERENCES_PATH = "/notifications/preferences";

    private final TemplateEngine engine = new TemplateEngine();
    private final EmailProperties properties;

    EmailTemplates(EmailProperties properties) {
        this.properties = properties;
        engine.addTemplateResolver(resolver("*.html", TemplateMode.HTML));
        engine.addTemplateResolver(resolver("*.txt", TemplateMode.TEXT));
    }

    record Body(String text, String html) {
    }

    Body render(EmailContent content, String recipientName) {
        Context context = new Context(Locale.ENGLISH, Map.of(
                "name", recipientName,
                "title", content.title(),
                "message", content.message(),
                "more", content.more(),
                "linkLabel", content.linkLabel(),
                "link", properties.link(content.linkPath()),
                "items", content.items().stream().map(item -> Map.of("title", item.title(), "detail", item.detail(),
                        "link", properties.link(item.linkPath()))).toList(),
                "preferencesLink", properties.link(PREFERENCES_PATH)));
        return new Body(engine.process("message.txt", context), engine.process("message.html", context));
    }

    private static ClassLoaderTemplateResolver resolver(String pattern, TemplateMode mode) {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver(EmailTemplates.class.getClassLoader());
        resolver.setPrefix("email/");
        resolver.setResolvablePatterns(Set.of(pattern));
        resolver.setTemplateMode(mode);
        resolver.setCharacterEncoding(StandardCharsets.UTF_8.name());
        return resolver;
    }
}
