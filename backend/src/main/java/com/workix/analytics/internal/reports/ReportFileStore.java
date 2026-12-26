package com.workix.analytics.internal.reports;

import com.workix.shared.tenant.TenantContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/**
 * The files of report exports, in the database in pieces, so that every instance of the application can offer them
 * and a large one never has to be in memory. Hibernate does not filter these queries: they name the organization.
 */
@Component
class ReportFileStore {

    static final int CHUNK_SIZE = 1024 * 1024;

    private final JdbcTemplate jdbc;

    ReportFileStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void save(UUID exportId, Path file) {
        UUID organizationId = organizationId();
        try (InputStream in = Files.newInputStream(file)) {
            int position = 0;
            for (byte[] chunk = in.readNBytes(CHUNK_SIZE); chunk.length > 0; chunk = in.readNBytes(CHUNK_SIZE)) {
                jdbc.update("""
                        insert into report_export_chunk (organization_id, export_id, position, content)
                        values (?, ?, ?, ?)""", organizationId, exportId, position++, chunk);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read a report file", e);
        }
    }

    /** Reads one piece at a time, each with its own connection, so a slow download does not keep one occupied. */
    void copyTo(UUID exportId, OutputStream out) throws IOException {
        UUID organizationId = organizationId();
        for (int position = 0; ; position++) {
            List<byte[]> chunk = jdbc.queryForList("""
                    select content from report_export_chunk
                    where organization_id = ? and export_id = ? and position = ?""", byte[].class, organizationId,
                    exportId, position);
            if (chunk.isEmpty()) {
                return;
            }
            out.write(chunk.getFirst());
        }
    }

    private static UUID organizationId() {
        return TenantContext.currentOrganization().orElseThrow();
    }
}
