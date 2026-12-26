package com.workix.analytics.internal.reports;

import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.failureanalysis.CapaRecords;
import com.workix.failureanalysis.CapaRecords.CapaQuery;
import com.workix.failureanalysis.CapaRecords.CapaRecord;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.organization.OrganizationSettingsLookup;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Corrective and preventive actions with their status as of now, by due date (US-10.4, US-12.3). The period is about
 * due dates; without one the report has every action, so nothing that is still open is missed.
 */
@Component
class CapaStatusReport implements ReportSource {

    private final CapaRecords actions;
    private final EquipmentCatalog equipment;
    private final UserDirectory users;
    private final OrganizationSettingsLookup settings;
    private final Clock clock;

    CapaStatusReport(CapaRecords actions, EquipmentCatalog equipment, UserDirectory users,
            OrganizationSettingsLookup settings, Clock clock) {
        this.actions = actions;
        this.equipment = equipment;
        this.users = users;
        this.settings = settings;
        this.clock = clock;
    }

    @Override
    public ReportType type() {
        return ReportType.CAPA_STATUS;
    }

    @Override
    public List<Column> columns() {
        return List.of(Column.text("Investigation", 10), Column.text("Investigation status", 10),
                Column.text("Asset code", 9), Column.text("Equipment", 14), Column.text("Type", 9),
                Column.text("Action", 26), Column.text("Owner", 13), Column.text("Due", 9),
                Column.text("Status", 9), Column.text("Overdue", 7), Column.text("Done", 11),
                Column.text("Verified", 11), Column.number("Times not effective", 8));
    }

    @Override
    public long count(ReportParameters parameters) {
        return actions.count(query(parameters));
    }

    @Override
    public void write(ReportParameters parameters, Consumer<List<Object>> rows) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), settings.timeZone());
        List<CapaRecord> found = actions.find(query(parameters));
        Map<UUID, EquipmentSummary> machines =
                equipment.findAll(found.stream().map(CapaRecord::equipmentId).distinct().toList());
        Map<UUID, UserSummary> owners =
                users.findUsers(found.stream().map(CapaRecord::ownerId).distinct().toList());
        for (CapaRecord action : found) {
            EquipmentSummary machine = machines.get(action.equipmentId());
            UserSummary owner = owners.get(action.ownerId());
            rows.accept(Arrays.asList(action.investigationLabel(), CellText.words(action.investigationStatus()),
                    machine.assetCode(), machine.name(), CellText.words(action.type()), action.description(),
                    owner == null ? null : owner.fullName(), action.dueDate(), CellText.words(action.status()),
                    action.isOverdue(today) ? "Yes" : "No", action.doneAt(), action.verifiedAt(),
                    action.ineffectiveCount()));
        }
    }

    private static CapaQuery query(ReportParameters parameters) {
        return new CapaQuery(parameters.from(), parameters.to(), parameters.equipmentId(), parameters.status());
    }
}
