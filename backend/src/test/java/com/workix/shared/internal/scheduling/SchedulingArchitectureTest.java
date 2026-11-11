package com.workix.shared.internal.scheduling;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.annotation.Schedules;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every scheduled job runs only once across all instances (NFR-05, sub-task 01.3.2): each {@code @Scheduled}
 * method has a complete, uniquely named {@code @SchedulerLock}, and is not itself transactional (the lock has to be
 * held around the whole transaction). See {@link SchedulingConfiguration} for the rules.
 */
class SchedulingArchitectureTest {

    static final JavaClasses MAIN_CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.workix");

    @Test
    void everyScheduledJobHasACompleteUniqueLockAndNoTransaction() {
        List<JavaMethod> jobs = scheduledMethods();
        assertThat(jobs).as("scheduled jobs found (the check must not be empty)")
                .extracting(JavaMethod::getFullName)
                .anyMatch(name -> name.contains("EventRetryJob.resendIncompleteEvents"));

        List<String> problems = new ArrayList<>();
        Map<String, String> lockNames = new HashMap<>();
        for (JavaMethod job : jobs) {
            String method = job.getOwner().getSimpleName() + "." + job.getName();
            if (!job.isAnnotatedWith(SchedulerLock.class)) {
                problems.add(method + ": @Scheduled without @SchedulerLock");
                continue;
            }
            SchedulerLock lock = job.getAnnotationOfType(SchedulerLock.class);
            if (lock.name().isBlank()) {
                problems.add(method + ": @SchedulerLock needs a name");
            } else if (lockNames.putIfAbsent(lock.name(), method) != null) {
                problems.add(method + ": lock name '" + lock.name() + "' is also used by "
                        + lockNames.get(lock.name()));
            }
            if (lock.lockAtMostFor().isBlank()) {
                problems.add(method + ": @SchedulerLock needs lockAtMostFor (longer than the longest run)");
            }
            if (lock.lockAtLeastFor().isBlank()) {
                problems.add(method + ": @SchedulerLock needs lockAtLeastFor (at least the clock difference)");
            }
            if (job.isAnnotatedWith(Transactional.class) || job.getOwner().isAnnotatedWith(Transactional.class)) {
                problems.add(method + ": must not be @Transactional; call a transactional service instead");
            }
        }
        assertThat(problems).isEmpty();
    }

    private static List<JavaMethod> scheduledMethods() {
        return MAIN_CLASSES.stream()
                .flatMap(type -> type.getMethods().stream())
                .filter(method -> method.isAnnotatedWith(Scheduled.class) || method.isAnnotatedWith(Schedules.class))
                .toList();
    }
}
