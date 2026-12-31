
package com.gesmio.platform.common.dto;

import java.util.List;
import org.springframework.data.domain.Page;

/**
 * Standard response structure for paginated API results.
 * Independent of generic CRUD services.
 */
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {

    public static <T> PageResponse<T> of(Page<T> page) {
        return new PageResponse<>(
                page.getContent(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }
}
