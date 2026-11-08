package com.workix.shared.web;

import org.springframework.data.domain.Page;

import java.util.List;
import java.util.function.Function;

/**
 * Standard response body for every paged list endpoint.
 * <p>
 * Requests use {@code page} (zero-based), {@code size} (default 20, maximum 100; larger values are capped at
 * 100) and {@code sort} (for example {@code sort=createdAt,desc}). Controllers accept these as
 * {@code @ParameterObject Pageable pageable} and return {@code PageResponse.of(page, mapper)}, so JPA
 * entities are never serialized directly.
 *
 * @param content       the items on this page
 * @param page          zero-based page index
 * @param size          requested page size
 * @param totalElements total number of matching items across all pages
 * @param totalPages    total number of pages
 */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

    public PageResponse {
        content = List.copyOf(content);
    }

    public static <T> PageResponse<T> of(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }

    public static <E, T> PageResponse<T> of(Page<E> page, Function<? super E, ? extends T> mapper) {
        return of(page.map(mapper));
    }
}
