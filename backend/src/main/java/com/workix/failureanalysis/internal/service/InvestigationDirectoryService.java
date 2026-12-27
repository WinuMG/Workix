package com.workix.failureanalysis.internal.service;

import com.workix.failureanalysis.InvestigationDirectory;
import com.workix.failureanalysis.internal.domain.Investigation;
import com.workix.failureanalysis.internal.domain.InvestigationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
class InvestigationDirectoryService implements InvestigationDirectory {

    private final InvestigationRepository investigations;

    InvestigationDirectoryService(InvestigationRepository investigations) {
        this.investigations = investigations;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, InvestigationSummary> findAll(Collection<UUID> ids) {
        return ids.isEmpty() ? Map.of() : investigations.findAllById(ids).stream()
                .collect(Collectors.toMap(Investigation::getId, found -> new InvestigationSummary(found.getId(),
                        Investigation.formatNumber(found.getNumber()), found.getStatus(), found.getEquipmentId())));
    }
}
