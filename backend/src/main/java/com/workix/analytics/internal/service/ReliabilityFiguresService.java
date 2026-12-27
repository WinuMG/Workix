package com.workix.analytics.internal.service;

import com.workix.analytics.ReliabilityFigures;
import com.workix.analytics.internal.domain.Reliability;
import com.workix.equipment.EquipmentFleet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
class ReliabilityFiguresService implements ReliabilityFigures {

    private final ReliabilityService reliability;
    private final EquipmentFleet fleet;

    ReliabilityFiguresService(ReliabilityService reliability, EquipmentFleet fleet) {
        this.reliability = reliability;
        this.fleet = fleet;
    }

    @Override
    @Transactional(readOnly = true)
    public List<EquipmentFigures> between(LocalDate from, LocalDate to) {
        return figures(from, to, null);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<EquipmentFigures> between(LocalDate from, LocalDate to, UUID equipmentId) {
        return fleet.find(equipmentId).isEmpty() ? Optional.empty()
                : figures(from, to, equipmentId).stream().findFirst();
    }

    private List<EquipmentFigures> figures(LocalDate from, LocalDate to, UUID equipmentId) {
        ReliabilityService.Report report = reliability.report(reliability.period(from, to), equipmentId);
        return report.equipment().stream().map(each -> {
            Reliability figures = each.figures();
            return new EquipmentFigures(each.equipment().id(), figures.failures(), figures.operating(),
                    figures.mtbf().orElse(null), figures.repairs(), figures.mttr().orElse(null), figures.unplanned(),
                    figures.downtimeCost(), report.currency());
        }).toList();
    }
}
