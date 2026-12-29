package com.workix.audit.internal;

import com.workix.audit.internal.AuditItem.Search;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** What records are called in the audit log, and how what someone types finds them (US-14.2). */
class AuditItemTest {

    @Test
    void recordsAreCalledWhatPeopleCallThem() {
        assertThat(AuditItem.label("WORK_ORDER", Map.of("number", 12))).isEqualTo("WO-000012");
        assertThat(AuditItem.label("FAILURE_REPORT", Map.of("number", 3L))).isEqualTo("FR-000003");
        assertThat(AuditItem.label("INVESTIGATION", Map.of("number", 7))).isEqualTo("INV-000007");
        assertThat(AuditItem.label("EQUIPMENT", Map.of("assetCode", "PRS-01"))).isEqualTo("PRS-01");
        assertThat(AuditItem.label("ROLE", Map.of("roleCode", "PLANNER"))).isEqualTo("PLANNER");
        assertThat(AuditItem.label("MAINTENANCE_SCHEDULE", Map.of("title", "Lubricate"))).isEqualTo("Lubricate");
        assertThat(AuditItem.label("PURCHASE_REQUEST", Map.of("number", 5))).isEqualTo("PR-000005");
        assertThat(AuditItem.label("SUPPLIER", Map.of("supplierName", "Bearings & Co"))).isEqualTo("Bearings & Co");
    }

    @Test
    void recordsWithoutANameStayUnnamed() {
        assertThat(AuditItem.label("WORK_ORDER", Map.of("reason", "Done"))).isNull();
        assertThat(AuditItem.label("ORGANIZATION", Map.of("number", 1))).isNull();
    }

    @ParameterizedTest
    @CsvSource({"WO-000012,WORK_ORDER,12", "wo12,WORK_ORDER,12", " FR-3 ,FAILURE_REPORT,3", "INV-000100,INVESTIGATION,100",
            "pr-000005,PURCHASE_REQUEST,5",
            "42,,42", "000042,,42"})
    void numbersAreRecognised(String typed, String entityType, String number) {
        Search search = Search.of(typed);
        assertThat(search.entityType()).isEqualTo(entityType);
        assertThat(search.number()).isEqualTo(number);
    }

    @Test
    void otherTextIsSearchedLiterally() {
        Search search = Search.of(" 100%_PRS\\ ");
        assertThat(search.number()).isNull();
        assertThat(search.entityType()).isNull();
        assertThat(search.pattern()).isEqualTo("%100\\%\\_PRS\\\\%");
    }
}
