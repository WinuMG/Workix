package com.workix.shared.internal.observability;

import com.workix.shared.web.RequestMetadata;
import org.slf4j.MDC;
import org.springframework.core.task.TaskDecorator;
import org.springframework.stereotype.Component;

/**
 * Gives log lines outside a request an id too (US-01.2). Work a request hands to another thread, such as an event
 * listener, keeps the id of that request. Work nobody asked for, such as a scheduled job, gets a new id on every run.
 * <p>
 * Spring Boot uses this for its task executor and its scheduler.
 */
@Component
class RequestIdTaskDecorator implements TaskDecorator {

    @Override
    public Runnable decorate(Runnable task) {
        String fromCaller = MDC.get(RequestMetadata.ATTRIBUTE);
        // A repeating task is decorated once and run many times, so a new id is made when it runs, not here.
        return () -> {
            String before = MDC.get(RequestMetadata.ATTRIBUTE);
            MDC.put(RequestMetadata.ATTRIBUTE, RequestMetadata.idFor(fromCaller));
            try {
                task.run();
            } finally {
                if (before == null) {
                    MDC.remove(RequestMetadata.ATTRIBUTE);
                } else {
                    MDC.put(RequestMetadata.ATTRIBUTE, before);
                }
            }
        };
    }
}
