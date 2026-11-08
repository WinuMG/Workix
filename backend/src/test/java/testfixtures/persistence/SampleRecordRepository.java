package testfixtures.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface SampleRecordRepository extends JpaRepository<SampleRecord, UUID> {
}
