package testfixtures.events;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface FixtureNoteRepository extends JpaRepository<FixtureNote, UUID> {
}
