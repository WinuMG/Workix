package com.workix.equipment.internal.web;

import com.workix.equipment.internal.service.MeterReadingService;
import com.workix.equipment.internal.service.MeterReadingService.ReadingView;
import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/equipment/{id}/meter-readings")
@Tag(name = "Equipment")
class MeterReadingController {

    private final MeterReadingService readings;

    MeterReadingController(MeterReadingService readings) {
        this.readings = readings;
    }

    @GetMapping
    @RequiresPermission(Permission.EQUIPMENT_READ)
    @Operation(summary = "List the hour-meter readings of one piece of equipment",
            description = "Always newest first (US-04.3); sort is ignored.")
    PageResponse<MeterReadingResponse> list(@PathVariable UUID id, @ParameterObject Pageable pageable) {
        return PageResponse.of(readings.list(id, pageable), MeterReadingResponse::of);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.METER_READING_RECORD)
    @Operation(summary = "Record what the hour meter shows", description = """
            Becomes the equipment's current reading. Without readAt it was read now. A reading lower than the \
            previous one is refused (422 METER_READING_TOO_LOW) unless meterReplaced is true. Readings are recorded \
            in order (422 METER_READING_NOT_AFTER_PREVIOUS) and not for the future (422 METER_READ_IN_FUTURE) or \
            for retired equipment (422 EQUIPMENT_RETIRED).""")
    MeterReadingResponse record(@PathVariable UUID id, @Valid @RequestBody RecordMeterReadingRequest request) {
        return MeterReadingResponse.of(readings.record(id, request.reading(), request.readAt(),
                Boolean.TRUE.equals(request.meterReplaced()), request.note()));
    }

    /**
     * @param reading       the hours the meter shows, with at most one decimal
     * @param readAt        when it was read; empty for now
     * @param meterReplaced the equipment got a new meter and this is its first reading
     */
    record RecordMeterReadingRequest(
            @NotNull @DecimalMin("0.0") @Digits(integer = 11, fraction = 1) BigDecimal reading,
            Instant readAt,
            Boolean meterReplaced,
            @Size(max = 500) String note) {
    }

    record PersonReference(UUID id, String fullName) {

        static PersonReference of(UserSummary user) {
            return user == null ? null : new PersonReference(user.id(), user.fullName());
        }
    }

    /**
     * @param runningHours hours the equipment ran according to all its meters; the difference between two readings is
     *                     what it ran in between, also when the meter was replaced
     * @param recordedBy   empty for a reading taken over from the equipment record
     */
    record MeterReadingResponse(UUID id, Instant readAt, BigDecimal reading, BigDecimal runningHours,
            boolean meterReplaced, String note, PersonReference recordedBy, Instant createdAt) {

        static MeterReadingResponse of(ReadingView view) {
            return new MeterReadingResponse(view.reading().getId(), view.reading().getReadAt(),
                    view.reading().getReading(), view.reading().getRunningHours(), view.reading().isMeterReplaced(),
                    view.reading().getNote(), PersonReference.of(view.recordedBy()), view.reading().getCreatedAt());
        }
    }
}
