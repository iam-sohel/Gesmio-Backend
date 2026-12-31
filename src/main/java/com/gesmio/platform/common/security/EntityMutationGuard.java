package com.gesmio.platform.common.security;

import java.beans.PropertyDescriptor;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;

/**
 * Prevents clients from controlling entity identity and audit fields during
 * create/update operations. This is a defense-in-depth utility; service-level
 * authorization and DTO validation are still required.
 */
public final class EntityMutationGuard {

    private static final Set<String> SERVER_MANAGED = Set.of(
            "id", "createdBy", "createdAt", "updatedBy", "updatedAt",
            "deletedAt", "deletedBy", "version", "tenantId", "organizationId"
    );

    private EntityMutationGuard() {
    }

    public static <T> T prepareForCreate(T entity, UUID actorId) {
        if (entity == null) {
            throw new IllegalArgumentException("Entity is required");
        }
        BeanWrapper wrapper = new BeanWrapperImpl(entity);
        setIfWritable(wrapper, "id", null);
        setIfWritable(wrapper, "createdBy", actorId);
        setIfWritable(wrapper, "createdAt", null);
        setIfWritable(wrapper, "updatedBy", null);
        setIfWritable(wrapper, "updatedAt", null);
        setIfWritable(wrapper, "deletedBy", null);
        setIfWritable(wrapper, "deletedAt", null);
        return entity;
    }

    /**
     * Copies only non-null mutable bean properties. Server-managed fields and
     * the caller-supplied exclusion list are never copied.
     */
    public static void copyMutableNonNullProperties(
            Object source, Object target, String[] additionalIgnoredProperties) {
        if (source == null || target == null) {
            throw new IllegalArgumentException("Source and target are required");
        }
        if (!target.getClass().isAssignableFrom(source.getClass())
                && !source.getClass().isAssignableFrom(target.getClass())) {
            throw new IllegalArgumentException("Source and target types are incompatible");
        }

        Set<String> ignored = new HashSet<>(SERVER_MANAGED);
        if (additionalIgnoredProperties != null) {
            ignored.addAll(Arrays.asList(additionalIgnoredProperties));
        }

        BeanWrapper sourceWrapper = new BeanWrapperImpl(source);
        BeanWrapper targetWrapper = new BeanWrapperImpl(target);
        for (PropertyDescriptor descriptor : sourceWrapper.getPropertyDescriptors()) {
            String name = descriptor.getName();
            if ("class".equals(name) || ignored.contains(name)
                    || !sourceWrapper.isReadableProperty(name)
                    || !targetWrapper.isWritableProperty(name)) {
                continue;
            }
            Object value = sourceWrapper.getPropertyValue(name);
            if (value != null) {
                targetWrapper.setPropertyValue(name, value);
            }
        }
    }

    private static void setIfWritable(BeanWrapper wrapper, String property, Object value) {
        if (wrapper.isWritableProperty(property)) {
            wrapper.setPropertyValue(property, value);
        }
    }
}
