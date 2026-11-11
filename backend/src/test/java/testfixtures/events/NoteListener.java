package testfixtures.events;

import com.workix.shared.tenant.TenantContext;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Fixture consumer. Records every delivery (static, so tests can see deliveries across application restarts) and
 * fails while {@link #failing} is set.
 */
@Component
public class NoteListener {

    /** What one delivery saw: the event, the organization scope, and the notes visible in that scope. */
    public record Delivery(UUID eventId, UUID scopeOrganization, boolean noteVisible, long visibleNotes) {
    }

    public static final List<Delivery> deliveries = new CopyOnWriteArrayList<>();
    public static volatile boolean failing;

    private final FixtureNoteRepository notes;

    NoteListener(FixtureNoteRepository notes) {
        this.notes = notes;
    }

    public static void reset() {
        deliveries.clear();
        failing = false;
    }

    @ApplicationModuleListener
    public void on(NoteRecorded event) {
        deliveries.add(new Delivery(event.eventId(), TenantContext.currentOrganization().orElse(null),
                notes.existsById(event.noteId()), notes.count()));
        if (failing) {
            throw new IllegalStateException("listener failure (test)");
        }
    }
}
