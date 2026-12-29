package com.workix.shared.internal.observability;

import com.workix.shared.web.RequestMetadata;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestIdTaskDecoratorTest {

    private final RequestIdTaskDecorator decorator = new RequestIdTaskDecorator();
    private final List<String> seen = new ArrayList<>();

    @AfterEach
    void clear() {
        MDC.clear();
    }

    @Test
    void workFromARequestKeepsItsId() {
        MDC.put(RequestMetadata.ATTRIBUTE, "request-1");
        Runnable task = decorator.decorate(this::remember);
        MDC.clear();

        task.run();

        assertThat(seen).containsExactly("request-1");
        assertThat(MDC.get(RequestMetadata.ATTRIBUTE)).isNull();
    }

    @Test
    void everyRunOfAJobGetsItsOwnId() {
        Runnable job = decorator.decorate(this::remember);

        job.run();
        job.run();

        assertThat(seen).hasSize(2).doesNotContainNull().doesNotHaveDuplicates();
    }

    @Test
    void theThreadGetsItsOwnIdBackEvenAfterAFailure() {
        Runnable task = decorator.decorate(() -> {
            throw new IllegalStateException("broken");
        });
        MDC.put(RequestMetadata.ATTRIBUTE, "of-the-thread");

        assertThatThrownBy(task::run).hasMessage("broken");

        assertThat(MDC.get(RequestMetadata.ATTRIBUTE)).isEqualTo("of-the-thread");
    }

    private void remember() {
        seen.add(MDC.get(RequestMetadata.ATTRIBUTE));
    }
}
