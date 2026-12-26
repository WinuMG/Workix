package com.workix.shared.web;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Callers may bring their own request id, but only a plausible one (US-14.1). */
class RequestMetadataTest {

    @Test
    void keepsAPlausibleIdFromTheCaller() {
        assertThat(RequestMetadata.idFor("req-42.a_b:c")).isEqualTo("req-42.a_b:c");
    }

    @Test
    void replacesMissingOddOrLongIds() {
        for (String odd : new String[] {null, "", "has space", "<script>", "x".repeat(101)}) {
            String id = RequestMetadata.idFor(odd);
            assertThat(UUID.fromString(id)).isNotNull();
        }
    }

    @Test
    void outsideARequestThereIsNothing() {
        assertThat(RequestMetadata.requestId()).isEmpty();
        assertThat(RequestMetadata.clientIp()).isEmpty();
    }
}
