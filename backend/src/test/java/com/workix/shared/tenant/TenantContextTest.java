package com.workix.shared.tenant;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The organization scope rules, without Spring or a database. */
class TenantContextTest {

    static final UUID ORG_A = UUID.fromString("0195f3a0-0000-7000-8000-00000000000a");
    static final UUID ORG_B = UUID.fromString("0195f3a0-0000-7000-8000-00000000000b");

    @AfterEach
    void noScopeLeftBehind() {
        assertThat(TenantContext.isActive()).isFalse();
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void noScopeByDefault() {
        assertThat(TenantContext.currentOrganization()).isEmpty();
        assertThat(TenantContext.isSystem()).isFalse();
        assertThat(TenantContext.tenantIdentifier()).isEqualTo(TenantContext.NO_ORGANIZATION);
    }

    @Test
    void scopeLastsForTheActionOnly() {
        UUID inside = TenantContext.callAs(ORG_A, () -> TenantContext.currentOrganization().orElseThrow());

        assertThat(inside).isEqualTo(ORG_A);
        assertThat(TenantContext.currentOrganization()).isEmpty();
    }

    @Test
    void hibernateGetsTheOrganizationOrTheSystemMarker() {
        assertThat(TenantContext.callAs(ORG_A, TenantContext::tenantIdentifier)).isEqualTo(ORG_A);
        assertThat(TenantContext.callAsSystem(TenantContext::tenantIdentifier)).isEqualTo(TenantContext.SYSTEM);
        assertThat(new OrganizationTenantResolver().isRoot(TenantContext.SYSTEM)).isTrue();
        assertThat(new OrganizationTenantResolver().isRoot(ORG_A)).isFalse();
        assertThat(new OrganizationTenantResolver().isRoot(TenantContext.NO_ORGANIZATION)).isFalse();
    }

    @Test
    void scopeIsRemovedWhenTheActionThrows() {
        assertThatThrownBy(() -> TenantContext.runAs(ORG_A, () -> {
            throw new IOException("boom");
        })).isInstanceOf(IOException.class);

        assertThat(TenantContext.isActive()).isFalse();
    }

    @Test
    void reenteringTheSameOrganizationIsAllowedAndKeepsTheOuterScope() {
        TenantContext.runAs(ORG_A, () -> {
            TenantContext.runAs(ORG_A, () -> assertThat(TenantContext.currentOrganization()).contains(ORG_A));
            assertThat(TenantContext.currentOrganization()).contains(ORG_A);
        });
    }

    @Test
    void switchingToAnotherOrganizationIsRejected() {
        TenantContext.runAs(ORG_A, () -> {
            assertThatThrownBy(() -> TenantContext.runAs(ORG_B, () -> {
            })).isInstanceOf(IllegalStateException.class).hasMessageContaining("cannot be nested");
            assertThat(TenantContext.currentOrganization()).contains(ORG_A);
        });
    }

    @Test
    void switchingBetweenSystemAndOrganizationIsRejected() {
        TenantContext.runAs(ORG_A, () -> assertThatThrownBy(() -> TenantContext.runAsSystem(() -> {
        })).isInstanceOf(IllegalStateException.class));
        TenantContext.runAsSystem(() -> assertThatThrownBy(() -> TenantContext.runAs(ORG_A, () -> {
        })).isInstanceOf(IllegalStateException.class));
    }

    @Test
    void scopeCannotStartInsideATransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(true);

        assertThatThrownBy(() -> TenantContext.runAs(ORG_A, () -> {
        })).isInstanceOf(IllegalStateException.class).hasMessageContaining("inside a transaction");
        assertThatThrownBy(() -> TenantContext.runAsSystem(() -> {
        })).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void reservedAndMissingIdsAreNotOrganizations() {
        for (UUID invalid : new UUID[] {null, TenantContext.NO_ORGANIZATION, TenantContext.SYSTEM}) {
            assertThat(TenantContext.isValidOrganizationId(invalid)).isFalse();
            assertThatThrownBy(() -> TenantContext.runAs(invalid, () -> {
            })).isInstanceOf(IllegalStateException.class);
        }
        assertThat(TenantContext.isValidOrganizationId(ORG_A)).isTrue();
    }

    @Test
    void scopeDoesNotLeakToTheNextTaskOnAPooledThread() throws Exception {
        try (ExecutorService singleThread = Executors.newSingleThreadExecutor()) {
            singleThread.submit(() -> {
                try {
                    TenantContext.runAs(ORG_A, () -> {
                        throw new IllegalArgumentException("task fails");
                    });
                } catch (IllegalArgumentException expected) {
                    // the first task failed inside its scope
                }
            }).get();

            boolean leaked = singleThread.submit(TenantContext::isActive).get();

            assertThat(leaked).isFalse();
        }
    }

    @Test
    void writesNeedTheRecordsOwnOrganization() {
        Object record = new Object();

        assertThatThrownBy(() -> TenantContext.checkWriteAllowed(null, record))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("No organization in context");
        TenantContext.runAsSystem(() -> assertThatThrownBy(() -> TenantContext.checkWriteAllowed(ORG_A, record))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("read-only"));
        TenantContext.runAs(ORG_B, () -> {
            assertThatThrownBy(() -> TenantContext.checkWriteAllowed(ORG_A, record))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("another organization");
            TenantContext.checkWriteAllowed(ORG_B, record);
            TenantContext.checkWriteAllowed(null, record);
        });
    }
}
