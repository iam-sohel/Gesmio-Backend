package com.gesmio.platform.common.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.gesmio.platform.tasks.entity.Task;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EntityMutationGuardTest {

    @Test
    void createClearsClientSuppliedIdentityAndAuditFields() {
        UUID actor = UUID.randomUUID();
        Task task = new Task();
        task.setId(UUID.randomUUID());
        task.setTitle("Prepare release");
        task.setCreatedBy(UUID.randomUUID());
        task.setCreatedAt(Instant.parse("2020-01-01T00:00:00Z"));

        EntityMutationGuard.prepareForCreate(task, actor);

        assertNull(task.getId());
        assertEquals(actor, task.getCreatedBy());
        assertNull(task.getCreatedAt());
        assertEquals("Prepare release", task.getTitle());
    }

    @Test
    void updateDoesNotCopyServerManagedFields() {
        UUID trustedActor = UUID.randomUUID();
        UUID attackerSuppliedActor = UUID.randomUUID();

        Task existing = new Task();
        existing.setTitle("Old title");
        existing.setCreatedBy(trustedActor);
        existing.setCreatedAt(Instant.parse("2021-01-01T00:00:00Z"));

        Task patch = new Task();
        patch.setTitle("Updated title");
        patch.setCreatedBy(attackerSuppliedActor);
        patch.setCreatedAt(Instant.parse("2025-01-01T00:00:00Z"));

        EntityMutationGuard.copyMutableNonNullProperties(patch, existing, null);

        assertEquals("Updated title", existing.getTitle());
        assertEquals(trustedActor, existing.getCreatedBy());
        assertEquals(Instant.parse("2021-01-01T00:00:00Z"), existing.getCreatedAt());
    }
}
