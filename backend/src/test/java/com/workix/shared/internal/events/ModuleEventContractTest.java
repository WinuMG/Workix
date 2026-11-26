package com.workix.shared.internal.events;

import org.junit.jupiter.api.Test;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every module event ({@code OrganizationScopedEvent}) follows the event rules (README "Events between modules", sub-task 01.3.1). The event registry
 * stores events as JSON and reads them back only when it re-sends one after a failure or a restart, so an event that
 * breaks these rules fails exactly when it matters most:
 * <ul>
 *   <li>a record in its module's top-level package (the module's public API);</li>
 *   <li>a {@code UUID eventId} (makes every stored event unique and lets listeners skip duplicates) and a
 *       {@code UUID organizationId};</li>
 *   <li>only plain values: ids, text, enums, times, numbers, and sets, lists and maps of those, or small records made
 *       of them. Never entities, which are neither stable as JSON nor safe to share between modules.</li>
 * </ul>
 */
class ModuleEventContractTest {

    private static final Set<Class<?>> PLAIN_TYPES = Set.of(UUID.class, String.class, Instant.class, LocalDate.class,
            Duration.class, BigDecimal.class, Integer.class, Long.class, Boolean.class, int.class, long.class,
            boolean.class);

    @Test
    void moduleEventsFollowTheEventRules() {
        List<Class<?>> events = ModuleEventTypes.all();
        assertThat(events).as("module events found (the check must not be empty)").isNotEmpty();

        List<String> problems = new ArrayList<>();
        for (Class<?> event : events) {
            String name = event.getSimpleName();
            if (!event.isRecord()) {
                problems.add(name + ": must be a record");
                continue;
            }
            if (!event.getPackageName().matches("com\\.workix\\.[a-z]+")) {
                problems.add(name + ": must be in its module's top-level package, not " + event.getPackageName());
            }
            Map<String, Class<?>> components = new LinkedHashMap<>();
            Arrays.stream(event.getRecordComponents()).forEach(c -> components.put(c.getName(), c.getType()));
            if (components.get("eventId") != UUID.class) {
                problems.add(name + ": needs a UUID eventId");
            }
            if (components.get("organizationId") != UUID.class) {
                problems.add(name + ": needs a UUID organizationId");
            }
            for (RecordComponent component : event.getRecordComponents()) {
                if (!isPlain(component.getGenericType())) {
                    problems.add(name + "." + component.getName() + ": " + component.getGenericType().getTypeName()
                            + " is not a plain value");
                }
            }
        }
        assertThat(problems).isEmpty();
    }

    private static boolean isPlain(Type type) {
        if (type instanceof ParameterizedType parameterized) {
            Class<?> raw = (Class<?>) parameterized.getRawType();
            boolean collection = raw == Set.class || raw == List.class || raw == Map.class;
            return collection && Arrays.stream(parameterized.getActualTypeArguments())
                    .allMatch(ModuleEventContractTest::isPlain);
        }
        if (!(type instanceof Class<?> plain)) {
            return false;
        }
        if (PLAIN_TYPES.contains(plain) || plain.isEnum()) {
            return true;
        }
        return plain.isRecord() && plain.getPackageName().startsWith("com.workix.")
                && Arrays.stream(plain.getRecordComponents()).allMatch(c -> isPlain(c.getGenericType()));
    }
}
