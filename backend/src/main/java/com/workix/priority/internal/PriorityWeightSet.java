package com.workix.priority.internal;

import com.workix.organization.OrganizationSettingsLookup.PriorityWeights;
import com.workix.shared.tenant.OrganizationOwnedRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;

/** One set of weights an organization calculated with, under its algorithm version (FR-07). Never changed. */
@Entity
@Table(name = "priority_weight_set")
class PriorityWeightSet extends OrganizationOwnedRecord {

    @Column(name = "algorithm_version", nullable = false, length = 20, updatable = false)
    private String algorithmVersion;

    @Column(name = "weight_criticality", nullable = false, precision = 3, scale = 2, updatable = false)
    private BigDecimal criticality;

    @Column(name = "weight_severity", nullable = false, precision = 3, scale = 2, updatable = false)
    private BigDecimal severity;

    @Column(name = "weight_impact", nullable = false, precision = 3, scale = 2, updatable = false)
    private BigDecimal impact;

    @Column(name = "weight_safety", nullable = false, precision = 3, scale = 2, updatable = false)
    private BigDecimal safety;

    @Column(name = "weight_urgency", nullable = false, precision = 3, scale = 2, updatable = false)
    private BigDecimal urgency;

    protected PriorityWeightSet() {
    }

    PriorityWeightSet(String algorithmVersion, PriorityWeights weights) {
        this.algorithmVersion = Objects.requireNonNull(algorithmVersion, "algorithmVersion");
        this.criticality = weights.criticality();
        this.severity = weights.severity();
        this.impact = weights.impact();
        this.safety = weights.safety();
        this.urgency = weights.urgency();
    }

    /** The first version is PRI-1.0; every new set of weights takes the next minor version. */
    static String version(long existingSets) {
        return "PRI-1." + existingSets;
    }

    String getAlgorithmVersion() {
        return algorithmVersion;
    }

    PriorityWeights weights() {
        return new PriorityWeights(criticality, severity, impact, safety, urgency);
    }
}
