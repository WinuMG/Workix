package testfixtures.events;

import com.workix.shared.tenant.TenantContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Saves a note and publishes {@link NoteRecorded} in the same transaction. */
@Service
public class NoteService {

    private final FixtureNoteRepository notes;
    private final ApplicationEventPublisher events;

    NoteService(FixtureNoteRepository notes, ApplicationEventPublisher events) {
        this.notes = notes;
        this.events = events;
    }

    @Transactional
    public NoteRecorded record(String message) {
        FixtureNote note = notes.save(new FixtureNote(message));
        NoteRecorded event = new NoteRecorded(UUID.randomUUID(), TenantContext.currentOrganization().orElseThrow(),
                note.getId());
        events.publishEvent(event);
        return event;
    }

    /** Saves and publishes, then fails: neither the note nor the event may survive. */
    @Transactional
    public void recordThenFail(String message) {
        record(message);
        throw new IllegalStateException("business rule broken after publishing");
    }
}
