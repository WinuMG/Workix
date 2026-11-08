package testfixtures.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface SampleEventRepository extends JpaRepository<SampleEvent, UUID> {
}
