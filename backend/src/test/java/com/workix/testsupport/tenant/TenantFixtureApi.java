package com.workix.testsupport.tenant;

import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.shared.error.NotFoundException;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Test-only endpoints over an organization-owned record, written the way real modules must write theirs
 * (load-then-modify, 404 for missing records, DTOs instead of entities). They give the tenant-isolation suite
 * something to test before the first business module exists. Found by component scanning in
 * {@code @SpringBootTest}s, like {@code IdentityTestSupport.PermissionProbeController}.
 */
public final class TenantFixtureApi {

    public static final String PATH = ApiPaths.V1 + "/test/tenant-records";
    /** Deliberately broken copy of the detail endpoint, see {@link LeakyController}. */
    public static final String LEAKY_PATH = ApiPaths.V1 + "/test/leaky-tenant-records";

    private TenantFixtureApi() {
    }

    public record CreateRequest(@NotBlank String name) {
    }

    public record UpdateRequest(@NotBlank String name, @NotNull Long version) {
    }

    public record RecordResponse(UUID id, String name, String status, long version) {

        static RecordResponse of(TenantFixtureRecord record) {
            return new RecordResponse(record.getId(), record.getName(), record.getStatus(), record.getVersion());
        }
    }

    @Service
    public static class RecordService {

        private final TenantFixtureRecordRepository records;

        RecordService(TenantFixtureRecordRepository records) {
            this.records = records;
        }

        @Transactional
        public RecordResponse create(CreateRequest request) {
            return RecordResponse.of(records.saveAndFlush(new TenantFixtureRecord(request.name())));
        }

        @Transactional(readOnly = true)
        public RecordResponse get(UUID id) {
            return RecordResponse.of(load(id));
        }

        @Transactional(readOnly = true)
        public PageResponse<RecordResponse> list(Pageable pageable) {
            return PageResponse.of(records.findAll(pageable), RecordResponse::of);
        }

        @Transactional
        public RecordResponse update(UUID id, UpdateRequest request) {
            TenantFixtureRecord record = load(id);
            record.checkVersion(request.version());
            record.rename(request.name());
            return RecordResponse.of(records.saveAndFlush(record));
        }

        @Transactional
        public RecordResponse archive(UUID id) {
            TenantFixtureRecord record = load(id);
            record.archive();
            return RecordResponse.of(records.saveAndFlush(record));
        }

        @Transactional
        public void delete(UUID id) {
            records.delete(load(id));
        }

        private TenantFixtureRecord load(UUID id) {
            return records.findById(id).orElseThrow(() -> NotFoundException.of("Record", id));
        }
    }

    @RestController
    @RequestMapping(PATH)
    public static class RecordController {

        private final RecordService service;

        RecordController(RecordService service) {
            this.service = service;
        }

        @PostMapping
        @ResponseStatus(HttpStatus.CREATED)
        @RequiresPermission(Permission.EQUIPMENT_MANAGE)
        RecordResponse create(@Valid @RequestBody CreateRequest request) {
            return service.create(request);
        }

        @GetMapping("/{id}")
        @RequiresPermission(Permission.EQUIPMENT_READ)
        RecordResponse get(@PathVariable UUID id) {
            return service.get(id);
        }

        @GetMapping
        @RequiresPermission(Permission.EQUIPMENT_READ)
        PageResponse<RecordResponse> list(@ParameterObject Pageable pageable) {
            return service.list(pageable);
        }

        @PutMapping("/{id}")
        @RequiresPermission(Permission.EQUIPMENT_MANAGE)
        RecordResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest request) {
            return service.update(id, request);
        }

        @PostMapping("/{id}/archive")
        @RequiresPermission(Permission.EQUIPMENT_MANAGE)
        RecordResponse archive(@PathVariable UUID id) {
            return service.archive(id);
        }

        @DeleteMapping("/{id}")
        @ResponseStatus(HttpStatus.NO_CONTENT)
        @RequiresPermission(Permission.EQUIPMENT_MANAGE)
        void delete(@PathVariable UUID id) {
            service.delete(id);
        }
    }

    /**
     * The mistake the suite must catch: a plain SQL query without {@code organization_id = ?}. Hibernate's filter
     * does not apply to SQL, so this returns any organization's record. Never write code like this.
     */
    @RestController
    @RequestMapping(LEAKY_PATH)
    public static class LeakyController {

        private final JdbcTemplate jdbc;

        LeakyController(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        @GetMapping("/{id}")
        @RequiresPermission(Permission.EQUIPMENT_READ)
        RecordResponse get(@PathVariable UUID id) {
            return jdbc.query("select id, name, status, version from test_tenant_record where id = ?",
                            (rs, row) -> new RecordResponse(rs.getObject("id", UUID.class), rs.getString("name"),
                                    rs.getString("status"), rs.getLong("version")), id)
                    .stream().findFirst().orElseThrow(() -> NotFoundException.of("Record", id));
        }
    }
}
