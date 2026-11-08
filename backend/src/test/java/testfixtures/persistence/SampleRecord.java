package testfixtures.persistence;

import com.workix.shared.domain.VersionedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "test_sample_record")
class SampleRecord extends VersionedEntity {

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    protected SampleRecord() {
    }

    SampleRecord(String name) {
        this.name = name;
    }

    void rename(String name) {
        this.name = name;
    }

    String getName() {
        return name;
    }
}
