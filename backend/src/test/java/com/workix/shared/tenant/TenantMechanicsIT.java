package com.workix.shared.tenant;

import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.testsupport.tenant.TenantFixtureNote;
import com.workix.testsupport.tenant.TenantFixtureNoteRepository;
import com.workix.testsupport.tenant.TenantFixtureRecord;
import com.workix.testsupport.tenant.TenantFixtureRecordRepository;
import jakarta.persistence.EntityManager;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * Hibernate's organization filter on real PostgreSQL (specification 8.4, sub-task 02.3.1): organization B cannot
 * see or change organization A's rows through any kind of query, and writes outside the right scope fail.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class TenantMechanicsIT {

    static final String NO_SCOPE_WRITE = "No organization in context: cannot write TenantFixtureRecord. "
            + "Run the change inside TenantContext.runAs(organizationId, ...).";
    static final String SYSTEM_SCOPE_WRITE = "System scope is read-only: cannot write TenantFixtureRecord. "
            + "Run the change inside TenantContext.runAs(organizationId, ...).";

    @Autowired
    TenantFixtureRecordRepository records;

    @Autowired
    TenantFixtureNoteRepository notes;

    @Autowired
    EntityManager entityManager;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    JdbcTemplate jdbc;

    UUID orgA;
    UUID orgB;
    UUID recordOfA;

    @BeforeEach
    void createRecordInA() {
        orgA = UUID.randomUUID();
        orgB = UUID.randomUUID();
        recordOfA = TenantContext.callAs(orgA, () -> records.save(new TenantFixtureRecord("press-" + orgA)).getId());
    }

    @Test
    void insertTakesTheOrganizationFromTheScope() {
        assertThat(jdbc.queryForObject("select organization_id from test_tenant_record where id = ?", UUID.class,
                recordOfA)).isEqualTo(orgA);
    }

    @Test
    void ownerSeesItsRecordThroughEveryQuery() {
        TenantContext.runAs(orgA, () -> {
            assertThat(records.findById(recordOfA)).isPresent();
            assertThat(records.existsById(recordOfA)).isTrue();
            assertThat(records.count()).isEqualTo(1);
            assertThat(records.findAll()).extracting(TenantFixtureRecord::getId).containsExactly(recordOfA);
            assertThat(records.findByName("press-" + orgA)).hasSize(1);
            assertThat(records.findByNamePrefix("press-")).hasSize(1);
        });
    }

    @Test
    void otherOrganizationSeesNothingOfIt() {
        TenantContext.runAs(orgB, () -> {
            assertThat(records.findById(recordOfA)).isEmpty();
            assertThat(records.existsById(recordOfA)).isFalse();
            assertThat(records.count()).isZero();
            assertThat(records.findAll()).isEmpty();
            assertThat(records.findAll(Pageable.ofSize(10)).getTotalElements()).isZero();
            assertThat(records.findAllById(List.of(recordOfA))).isEmpty();
            assertThat(records.findByName("press-" + orgA)).isEmpty();
            assertThat(records.findByNamePrefix("press-")).isEmpty();
            TenantFixtureRecord found = tx.execute(status -> entityManager.find(TenantFixtureRecord.class, recordOfA));
            Long jpqlCount = tx.execute(status -> entityManager
                    .createQuery("select count(r) from TenantFixtureRecord r", Long.class).getSingleResult());
            assertThat(found).isNull();
            assertThat(jpqlCount).isZero();
        });
    }

    @Test
    void otherOrganizationCannotChangeItWithBulkQueries() {
        TenantContext.runAs(orgB, () -> {
            assertThat(records.renameBulk(recordOfA, "hijacked")).isZero();
            assertThat(records.deleteBulk(recordOfA)).isZero();
        });

        assertThat(jdbc.queryForObject("select name from test_tenant_record where id = ?", String.class, recordOfA))
                .isEqualTo("press-" + orgA);
    }

    @Test
    void otherOrganizationCannotDeleteItById() {
        TenantContext.runAs(orgB, () -> records.deleteById(recordOfA));

        assertThat(jdbc.queryForObject("select count(*) from test_tenant_record where id = ?", Integer.class,
                recordOfA)).isOne();
    }

    @Test
    void savingWithAnotherOrganizationIsRejected() {
        assertThat(failure(() -> TenantContext.runAs(orgB, () -> records.save(new TenantFixtureRecord(orgA, "x")))))
                .isEqualTo("Cannot write TenantFixtureRecord of another organization.");
        assertThat(failure(() -> TenantContext.runAs(orgB, () -> notes.save(new TenantFixtureNote(orgA, "x")))))
                .isEqualTo("Cannot write TenantFixtureNote of another organization.");
    }

    @Test
    void repositoriesFailWithoutAScope() {
        assertThatThrownBy(() -> records.findById(recordOfA))
                .hasMessageContaining("No organization in context: CrudRepository.findById");
        assertThatThrownBy(() -> records.findByName("x")).hasMessageContaining("No organization in context");
        assertThatThrownBy(() -> notes.save(new TenantFixtureNote("x"))).hasMessageContaining("No organization");
    }

    @Test
    void writesWithoutAScopeFailEvenWithoutARepository() {
        assertThat(failure(() -> tx.executeWithoutResult(
                status -> entityManager.persist(new TenantFixtureRecord("x")))))
                .isEqualTo(NO_SCOPE_WRITE);
    }

    @Test
    void readsWithoutAScopeFindNothingEvenWithoutARepository() {
        Long count = tx.execute(status -> entityManager
                .createQuery("select count(r) from TenantFixtureRecord r", Long.class).getSingleResult());

        assertThat(count).isZero();
    }

    @Test
    void systemScopeReadsEveryOrganizationButCannotWrite() {
        TenantContext.runAs(orgB, () -> records.save(new TenantFixtureRecord("pump-" + orgB)));

        TenantContext.runAsSystem(() -> {
            assertThat(records.findById(recordOfA)).isPresent();
            assertThat(records.findByNamePrefix("pump-" + orgB)).hasSize(1);
        });
        assertThat(failure(() -> TenantContext.runAsSystem(() -> records.save(new TenantFixtureRecord(orgA, "y")))))
                .isEqualTo(SYSTEM_SCOPE_WRITE);
        assertThat(failure(() -> TenantContext.runAsSystem(() -> tx.executeWithoutResult(
                status -> records.findById(recordOfA).orElseThrow().rename("changed")))))
                .isEqualTo(SYSTEM_SCOPE_WRITE);
    }

    @Test
    void ownerCanUpdateAndDelete() {
        TenantContext.runAs(orgA, () -> {
            tx.executeWithoutResult(status -> records.findById(recordOfA).orElseThrow().rename("renamed"));
            assertThat(records.findById(recordOfA).orElseThrow().getName()).isEqualTo("renamed");
            records.deleteById(recordOfA);
            assertThat(records.existsById(recordOfA)).isFalse();
        });
    }

    @Test
    void appendOnlyRecordsAreFilteredToo() {
        UUID noteOfA = TenantContext.callAs(orgA, () -> notes.save(new TenantFixtureNote("reading")).getId());

        TenantContext.runAs(orgB, () -> assertThat(notes.findById(noteOfA)).isEmpty());
        TenantContext.runAs(orgA, () -> assertThat(notes.findById(noteOfA).orElseThrow().getOrganizationId())
                .isEqualTo(orgA));
    }

    /** The message of the innermost cause of the failure (JPA and Spring may wrap the original exception). */
    private static String failure(ThrowingCallable call) {
        Throwable thrown = catchThrowable(call);
        assertThat(thrown).as("expected a failure").isNotNull();
        return NestedExceptionUtils.getMostSpecificCause(thrown).getMessage();
    }
}
