package testfixtures.persistence;

import com.workix.shared.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "test_sample_event")
class SampleEvent extends BaseEntity {

    @Column(name = "message", nullable = false, length = 100)
    private String message;

    protected SampleEvent() {
    }

    SampleEvent(String message) {
        this.message = message;
    }
}
