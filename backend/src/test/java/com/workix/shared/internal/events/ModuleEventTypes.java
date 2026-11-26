package com.workix.shared.internal.events;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.workix.shared.tenant.OrganizationScopedEvent;

import java.lang.reflect.Constructor;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Finds every module event in the main code (every type implementing {@link OrganizationScopedEvent}) and builds
 * sample instances of them, for the event contract tests.
 */
final class ModuleEventTypes {

    private static final Instant SAMPLE_INSTANT = Instant.parse("2026-11-02T08:00:00Z");

    private ModuleEventTypes() {
    }

    /** Every class implementing {@link OrganizationScopedEvent} in {@code com.workix} (main code only). */
    static List<Class<?>> all() {
        return new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.workix")
                .stream()
                .filter(type -> type.isAssignableTo(OrganizationScopedEvent.class) && !type.isInterface())
                .<Class<?>>map(JavaClass::reflect)
                .sorted(Comparator.comparing(Class::getName))
                .toList();
    }

    /** An instance of the record {@code type} with a sample value in every component. */
    static Object sample(Class<?> type) {
        RecordComponent[] components = type.getRecordComponents();
        Object[] values = Arrays.stream(components).map(component -> sampleOf(component.getGenericType())).toArray();
        try {
            Constructor<?> constructor = type.getDeclaredConstructor(
                    Arrays.stream(components).map(RecordComponent::getType).toArray(Class<?>[]::new));
            constructor.setAccessible(true);
            return constructor.newInstance(values);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot create a sample " + type.getName(), e);
        }
    }

    private static Object sampleOf(Type type) {
        if (type instanceof ParameterizedType parameterized) {
            Class<?> raw = (Class<?>) parameterized.getRawType();
            Type[] arguments = parameterized.getActualTypeArguments();
            if (Set.class.isAssignableFrom(raw)) {
                return Set.of(sampleOf(arguments[0]));
            }
            if (List.class.isAssignableFrom(raw)) {
                return List.of(sampleOf(arguments[0]));
            }
            if (Map.class.isAssignableFrom(raw)) {
                return Map.of(sampleOf(arguments[0]), sampleOf(arguments[1]));
            }
            throw new IllegalArgumentException("No sample for " + type);
        }
        Class<?> plain = (Class<?>) type;
        if (plain == UUID.class) {
            return UUID.randomUUID();
        }
        if (plain == String.class) {
            return "sample";
        }
        if (plain.isEnum()) {
            return plain.getEnumConstants()[0];
        }
        if (plain == Instant.class) {
            return SAMPLE_INSTANT;
        }
        if (plain == LocalDate.class) {
            return LocalDate.of(2026, 11, 2);
        }
        if (plain == Duration.class) {
            return Duration.ofMinutes(90);
        }
        if (plain == BigDecimal.class) {
            return new BigDecimal("1250.50");
        }
        if (plain == int.class || plain == Integer.class) {
            return 7;
        }
        if (plain == long.class || plain == Long.class) {
            return 7L;
        }
        if (plain == boolean.class || plain == Boolean.class) {
            return true;
        }
        if (plain.isRecord()) {
            return sample(plain);
        }
        throw new IllegalArgumentException("No sample for " + type);
    }
}
