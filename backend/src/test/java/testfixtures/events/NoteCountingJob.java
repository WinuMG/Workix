package testfixtures.events;

import com.workix.shared.tenant.OrganizationJobs;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A locked job shaped like the real ones (preventive work orders, digests): it goes through the organizations with
 * {@link OrganizationJobs} and reads each organization's data in that organization's scope.
 */
@Component
public class NoteCountingJob {

    public static final String LOCK_NAME = "fixture-note-counting";

    private final FixtureNoteRepository notes;
    private final Map<UUID, Long> counts = new ConcurrentHashMap<>();

    NoteCountingJob(FixtureNoteRepository notes) {
        this.notes = notes;
    }

    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "PT1M", lockAtLeastFor = "PT0S")
    public void countNotes(Collection<UUID> organizations) {
        OrganizationJobs.forEach(LOCK_NAME, organizations, organizationId -> counts.put(organizationId, notes.count()));
    }

    /** Notes counted per organization by the runs so far (a method: the bean is a proxy). */
    public Map<UUID, Long> counts() {
        return Map.copyOf(counts);
    }

    public void reset() {
        counts.clear();
    }
}
