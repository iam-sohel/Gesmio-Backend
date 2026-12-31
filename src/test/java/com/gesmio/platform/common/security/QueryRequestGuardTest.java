package com.gesmio.platform.common.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.identity.entity.User;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

class QueryRequestGuardTest {
    @Test
    void allowsScalarFiltersAndSorts() {
        assertDoesNotThrow(() -> QueryRequestGuard.validate(User.class,
                Map.of("email", "admin@example.com"),
                PageRequest.of(0, 20, Sort.by("createdAt"))));
    }

    @Test
    void rejectsSensitiveAndUnknownFilters() {
        assertThrows(BadRequestException.class, () -> QueryRequestGuard.validate(User.class,
                Map.of("passwordHash", "x"), PageRequest.of(0, 20)));
        assertThrows(BadRequestException.class, () -> QueryRequestGuard.validate(User.class,
                Map.of("roles.name", "ADMIN"), PageRequest.of(0, 20)));
    }

    @Test
    void rejectsSensitiveSortsAndOversizedPages() {
        assertThrows(BadRequestException.class, () -> QueryRequestGuard.validate(User.class,
                Map.of(), PageRequest.of(0, 20, Sort.by("passwordHash"))));
        assertThrows(BadRequestException.class, () -> QueryRequestGuard.validate(User.class,
                Map.of(), PageRequest.of(0, 101)));
    }
}
