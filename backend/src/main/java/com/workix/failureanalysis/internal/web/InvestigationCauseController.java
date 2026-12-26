package com.workix.failureanalysis.internal.web;

import com.workix.failureanalysis.CauseStatus;
import com.workix.failureanalysis.internal.service.FishboneService;
import com.workix.failureanalysis.internal.service.FishboneService.CauseFilter;
import com.workix.failureanalysis.internal.web.InvestigationCauseDtos.AddCauseRequest;
import com.workix.failureanalysis.internal.web.InvestigationCauseDtos.CauseResponse;
import com.workix.failureanalysis.internal.web.InvestigationCauseDtos.ReviewCauseRequest;
import com.workix.failureanalysis.internal.web.InvestigationCauseDtos.UpdateCauseRequest;
import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/investigation-causes")
@Tag(name = "Fishbone analysis", description = "Possible causes of a failure under six headings (US-10.5)")
class InvestigationCauseController {

    private static final String WHO = " The investigator, or a maintenance manager (FAILURE_INVESTIGATE), while the "
            + "investigation is still to be done.";

    private final FishboneService fishbone;

    InvestigationCauseController(FishboneService fishbone) {
        this.fishbone = fishbone;
    }

    @GetMapping
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "List possible causes", description = """
            Oldest first. investigationId gives one investigation's fishbone; an investigation has at most 100 \
            causes, so size=100 is all of them.""")
    PageResponse<CauseResponse> list(
            @RequestParam(required = false) UUID investigationId,
            @RequestParam(required = false) CauseStatus status,
            @ParameterObject @PageableDefault(sort = {"createdAt", "id"}) Pageable pageable) {
        return PageResponse.of(fishbone.list(new CauseFilter(investigationId, status), pageable), CauseResponse::of);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "Add a possible cause under one of the six headings", description = "It starts as POSSIBLE."
            + WHO)
    CauseResponse add(@Valid @RequestBody AddCauseRequest request) {
        return CauseResponse.of(fishbone.add(request.investigationId(), request.heading(), request.description()));
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "Get one cause")
    CauseResponse get(@PathVariable UUID id) {
        return CauseResponse.of(fishbone.get(id));
    }

    @PutMapping("/{id}")
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "Correct the wording or the heading", description = "Only while the cause is POSSIBLE."
            + WHO)
    CauseResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateCauseRequest request) {
        return CauseResponse.of(fishbone.update(id, request.version(), request.heading(), request.description()));
    }

    @PostMapping("/{id}/review")
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "Confirm a cause or rule it out", description = """
            status=CONFIRMED or RULED_OUT, with an optional note of what the check showed; POSSIBLE takes the review \
            back.""" + WHO)
    CauseResponse review(@PathVariable UUID id, @Valid @RequestBody ReviewCauseRequest request) {
        return CauseResponse.of(fishbone.review(id, request.version(), request.status(), request.note()));
    }
}
