package com.workix.shared.web;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PageResponseTest {

    @Test
    void mapsPageMetadataAndContent() {
        var page = new PageImpl<>(List.of(1, 2, 3), PageRequest.of(2, 3), 10);

        PageResponse<String> response = PageResponse.of(page, n -> "item-" + n);

        assertThat(response.content()).containsExactly("item-1", "item-2", "item-3");
        assertThat(response.page()).isEqualTo(2);
        assertThat(response.size()).isEqualTo(3);
        assertThat(response.totalElements()).isEqualTo(10);
        assertThat(response.totalPages()).isEqualTo(4);
    }

    @Test
    void emptyPageHasNoContent() {
        PageResponse<String> response = PageResponse.of(new PageImpl<String>(List.of(), PageRequest.of(0, 20), 0));

        assertThat(response.content()).isEmpty();
        assertThat(response.totalElements()).isZero();
        assertThat(response.totalPages()).isZero();
    }
}
