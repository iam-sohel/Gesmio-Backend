package com.gesmio.platform.common.security;

import java.beans.PropertyDescriptor;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;

/**
 * Prevents entity-bound administrative endpoints from changing persistence-managed
 * and credential fields. Module services remain separate; this is only a shared
 * low-level mutation guard, not a generic CRUD service.
 */
public final class EntityMutationGuard {

    private static final Set<String> SERVER_MANAGED = Set.of(
            "class", "id", "version", "system",
            "createdAt", "createdBy", "updatedAt", "updatedBy",
            "assignedAt", "assignedBy", "grantedAt", "grantedBy",
            "revokedAt", "approvedAt", "approvedBy",
            "reviewedAt", "reviewedBy", "actedAt",
            "uploadedAt", "uploadedBy", "requestedAt", "requestedBy",
            "authorUserId", "verifiedAt", "deletedAt",
            "passwordHash", "tokenHash", "secret", "secretKey",
            "recoveryCodes", "mfaSecret", "resetToken"
    );

    private EntityMutationGuard() {
    }

    public static void prepareForCreate(Object entity, UUID actorId) {
        BeanWrapper bean = new BeanWrapperImpl(entity);
        clearServerManaged(bean);
        if (bean.isWritableProperty("system")) {
            bean.setPropertyValue("system", Boolean.FALSE);
        }
        setActor(bean, "createdBy", actorId);
        setActor(bean, "uploadedBy", actorId);
        setActor(bean, "assignedBy", actorId);
        setActor(bean, "grantedBy", actorId);
        setActor(bean, "requestedBy", actorId);
        setActor(bean, "authorUserId", actorId);
    }

    public static void copyMutableNonNullProperties(Object source, Object target, UUID actorId) {
        BeanWrapper from = new BeanWrapperImpl(source);
        BeanWrapper to = new BeanWrapperImpl(target);
        for (PropertyDescriptor descriptor : from.getPropertyDescriptors()) {
            String name = descriptor.getName();
            if (SERVER_MANAGED.contains(name)
                    || !from.isReadableProperty(name)
                    || !to.isWritableProperty(name)) {
                continue;
            }
            Object value = from.getPropertyValue(name);
            if (value != null) {
                to.setPropertyValue(name, value);
            }
        }
        setActor(to, "updatedBy", actorId);
    }

    private static void clearServerManaged(BeanWrapper bean) {
        for (String name : SERVER_MANAGED) {
            if (!bean.isWritableProperty(name)) {
                continue;
            }
            Class<?> type = bean.getPropertyType(name);
            if (type != null && !type.isPrimitive()) {
                bean.setPropertyValue(name, null);
            }
        }
    }

    private static void setActor(BeanWrapper bean, String property, UUID actorId) {
        if (actorId != null && bean.isWritableProperty(property)) {
            bean.setPropertyValue(property, actorId);
        }
    }
}
