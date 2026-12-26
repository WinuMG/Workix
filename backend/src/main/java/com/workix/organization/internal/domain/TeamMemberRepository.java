package com.workix.organization.internal.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TeamMemberRepository extends JpaRepository<TeamMember, UUID> {

    Optional<TeamMember> findByTeamIdAndUserIdAndLeftAtIsNull(UUID teamId, UUID userId);

    List<TeamMember> findByLeftAtIsNull();

    List<TeamMember> findByUserId(UUID userId);

    /** Newest first. {@code current} says whether to return who is in the team now, or who left; empty means both. */
    @Query("select m from TeamMember m where m.teamId = :teamId "
            + "and (:current is null or (:current = true and m.leftAt is null) "
            + "or (:current = false and m.leftAt is not null)) order by m.joinedAt desc, m.id desc")
    Page<TeamMember> findOfTeam(@Param("teamId") UUID teamId, @Param("current") Boolean current, Pageable pageable);

    @Query("select new com.workix.organization.internal.domain.TeamSize(m.teamId, count(m)) from TeamMember m "
            + "where m.leftAt is null and m.teamId in :teamIds group by m.teamId")
    List<TeamSize> countCurrent(@Param("teamIds") Collection<UUID> teamIds);
}
