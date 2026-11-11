package testfixtures.events;

import com.workix.shared.tenant.OrganizationOwnedRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

/** Organization-owned business record of the fixture (table {@code test_tenant_note}). */
@Entity
@Immutable
@Table(name = "test_tenant_note")
public class FixtureNote extends OrganizationOwnedRecord {

    @Column(name = "message", nullable = false, length = 100)
    private String message;

    protected FixtureNote() {
    }

    FixtureNote(String message) {
        this.message = message;
    }

    public String getMessage() {
        return message;
    }
}
