package com.workix.failureanalysis.internal.domain;

import com.workix.failureanalysis.InvestigationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface InvestigationFailureRepository extends JpaRepository<InvestigationFailure, UUID> {

    /** Which investigation covers each of these failure reports; reports no investigation covers are left out. */
    @Query("""
            select f.failureReportId as failureReportId, i.id as investigationId, i.number as number,
                   i.status as status
            from InvestigationFailure f join f.investigation i
            where f.failureReportId in :reportIds""")
    List<Coverage> findCoverage(@Param("reportIds") Collection<UUID> reportIds);

    boolean existsByFailureReportId(UUID failureReportId);

    interface Coverage {

        UUID getFailureReportId();

        UUID getInvestigationId();

        long getNumber();

        InvestigationStatus getStatus();
    }
}
