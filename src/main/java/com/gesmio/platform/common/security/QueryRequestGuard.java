package com.gesmio.platform.common.security;

import com.gesmio.platform.common.exception.BadRequestException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.time.temporal.Temporal;
import java.util.*;
import org.springframework.data.domain.Pageable;

/** Validates dynamic filter and sort requests before they reach Spring Data/JPA. */
public final class QueryRequestGuard {
    private static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> RESERVED = Set.of("page", "size", "sort");
    private static final Set<String> SENSITIVE = Set.of(
        "password", "passwordHash", "token", "tokenHash", "secret", "secretKey",
        "mfaSecret", "recoveryCodes", "resetToken", "credential", "authorization",
        "privateKey", "apiKey", "accessToken", "refreshToken"
    );
    private QueryRequestGuard() {}

    public static void validate(Class<?> entityType, Map<String, String> filters, Pageable pageable) {
        if (pageable == null) throw new BadRequestException("Pagination is required");
        if (pageable.getPageSize() < 1 || pageable.getPageSize() > MAX_PAGE_SIZE)
            throw new BadRequestException("Page size must be between 1 and " + MAX_PAGE_SIZE);
        Set<String> allowed = scalarProperties(entityType);
        if (filters != null) {
            for (String key : filters.keySet()) {
                if (key == null || key.isBlank()) {
                    throw new BadRequestException("Filter field name is required");
                }
                if (RESERVED.contains(key)) continue;
                if (!allowed.contains(key)) {
                    throw new BadRequestException("Filtering by '" + key + "' is not supported");
                }
            }
        }
        pageable.getSort().forEach(order -> {
            String property = order.getProperty();
            if (property == null || property.isBlank() || !allowed.contains(property)) {
                throw new BadRequestException("Sorting by '" + property + "' is not supported");
            }
        });
    }

    private static Set<String> scalarProperties(Class<?> type) {
        Set<String> result = new HashSet<>();
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                int modifiers = field.getModifiers();
                if (Modifier.isStatic(modifiers) || Modifier.isTransient(modifiers) || field.isSynthetic()) continue;
                Class<?> valueType = field.getType();
                if (isScalar(valueType) && !isSensitive(field.getName())) result.add(field.getName());
            }
        }
        return result;
    }

    private static boolean isScalar(Class<?> type) {
        return type.isPrimitive() || type.isEnum() || type == String.class || type == UUID.class
            || Number.class.isAssignableFrom(type) || type == Boolean.class || type == Character.class
            || Date.class.isAssignableFrom(type) || Temporal.class.isAssignableFrom(type)
            || type == BigDecimal.class;
    }

    private static boolean isSensitive(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return SENSITIVE.stream().anyMatch(s -> lower.contains(s.toLowerCase(Locale.ROOT)));
    }
}
