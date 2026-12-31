package com.gesmio.platform.documents.service;


import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.documents.entity.DocumentPermission;
import com.gesmio.platform.documents.repository.DocumentPermissionRepository;
import com.gesmio.platform.documents.repository.DocumentRepository;
import com.gesmio.platform.identity.repository.UserRepository;
import com.gesmio.platform.authorization.repository.RoleRepository;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Entity-specific CRUD implementation for DocumentPermission. */
@Service
@Transactional
public class DocumentPermissionService {

    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    private static final Set<String> ALLOWED_FILTERS = Set.of("documentId", "userId", "roleId", "permissionLevel");
    // Server-managed and credential/security fields are never client-updateable through generic entity binding.
    private static final Set<String> NEVER_COPIED = Set.of(
            "class", "id", "createdAt", "createdBy", "updatedAt", "updatedBy",
            "passwordHash", "tokenHash", "secret", "secretKey", "recoveryCodes",
            "mfaSecret", "resetToken", "verifiedAt", "approvedBy", "approvedAt",
            "uploadedBy", "grantedBy", "revokedAt"
    );
    private static final List<String> AUTO_USER_PROPS = List.of(
            "createdBy", "uploadedBy", "assignedBy", "grantedBy", "requestedBy", "authorUserId", "updatedBy"
    );

    private final DocumentPermissionRepository repository;
    private final AuditService auditService;
    private final DocumentRepository documents;
    private final UserRepository users;
    private final RoleRepository roles;
    private final DocumentService documentService;

    public DocumentPermissionService(DocumentPermissionRepository repository, AuditService auditService,
                                     DocumentRepository documents, UserRepository users, RoleRepository roles, DocumentService documentService) {
        this.repository = repository;
        this.auditService = auditService;
        this.documents = documents;
        this.users = users;
        this.roles = roles;
        this.documentService = documentService;
    }

    @Transactional(readOnly = true)
    public PageResponse<DocumentPermission> list(Map<String, String> filters, Pageable pageable) {
        if (!SecurityUtils.hasRole("ADMIN")) throw new org.springframework.security.access.AccessDeniedException("Only administrators can list document permissions");
        QueryRequestGuard.validate(DocumentPermission.class, filters, pageable);
        Map<String, String> safeFilters = filters == null ? Map.of() : filters;
        Specification<DocumentPermission> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            for (Map.Entry<String, String> entry : safeFilters.entrySet()) {
                String field = entry.getKey();
                if (RESERVED_PARAMS.contains(field)) continue;
                if (!ALLOWED_FILTERS.contains(field)) throw new BadRequestException("Filtering by '" + field + "' is not supported");
                String raw = entry.getValue();
                if (raw == null || raw.isBlank()) throw new BadRequestException("Filter '" + field + "' cannot be empty");
                Path<?> path = root.get(field);
                predicates.add(cb.equal(path, convert(path.getJavaType(), field, raw.trim())));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<DocumentPermission> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public DocumentPermission get(UUID id) {
        DocumentPermission permission = repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("document_permissions not found: " + id));
        documentService.assertManageAccess(permission.getDocumentId());
        return permission;
    }

    public DocumentPermission create(DocumentPermission entity) {
        if (entity == null) throw new BadRequestException("Document permission is required");
        entity.setId(null);
        entity.setGrantedBy(SecurityUtils.currentUserIdOrNull());
        if (entity.getDocumentId() == null) throw new BadRequestException("Document ID is required");
        if (!documents.existsById(entity.getDocumentId())) throw new ResourceNotFoundException("Document not found: " + entity.getDocumentId());
        documentService.assertManageAccess(entity.getDocumentId());
        if ((entity.getUserId() == null) == (entity.getRoleId() == null)) throw new BadRequestException("Specify exactly one of userId or roleId");
        if (entity.getUserId() != null && !users.existsById(entity.getUserId())) throw new ResourceNotFoundException("User not found: " + entity.getUserId());
        if (entity.getRoleId() != null && !roles.existsById(entity.getRoleId())) throw new ResourceNotFoundException("Role not found: " + entity.getRoleId());
        if (entity.getUserId() != null && repository.existsByDocumentIdAndUserIdAndRevokedAtIsNull(entity.getDocumentId(), entity.getUserId())) throw new BadRequestException("Active document permission already exists for user");
        if (entity.getRoleId() != null && repository.existsByDocumentIdAndRoleIdAndRevokedAtIsNull(entity.getDocumentId(), entity.getRoleId())) throw new BadRequestException("Active document permission already exists for role");
        entity.setPermissionLevel(entity.getPermissionLevel() == null ? "VIEW" : entity.getPermissionLevel().trim().toUpperCase(java.util.Locale.ROOT));
        if (!Set.of("VIEW", "DOWNLOAD", "EDIT", "MANAGE").contains(entity.getPermissionLevel())) throw new BadRequestException("Unsupported permission level");
        DocumentPermission saved = repository.save(entity);
        auditService.record("CREATE", "document_permissions", saved.getId(), "SUCCESS");
        return saved;
    }

    public DocumentPermission update(UUID id, DocumentPermission patch) {
        if (patch == null) throw new BadRequestException("Document permission update is required");
        DocumentPermission existing = get(id);
        documentService.assertManageAccess(existing.getDocumentId());
        if (patch.getPermissionLevel() != null) { String level = patch.getPermissionLevel().trim().toUpperCase(java.util.Locale.ROOT); if (!Set.of("VIEW", "DOWNLOAD", "EDIT", "MANAGE").contains(level)) throw new BadRequestException("Unsupported permission level"); existing.setPermissionLevel(level); }
        if (patch.getRevokedAt() != null) existing.setRevokedAt(patch.getRevokedAt());
        DocumentPermission saved = repository.save(existing);
        auditService.record("UPDATE", "document_permissions", id, "SUCCESS");
        return saved;
    }

    public void delete(UUID id) {
        DocumentPermission existing = get(id);
        documentService.assertManageAccess(existing.getDocumentId());
        repository.delete(existing);
        repository.flush();
        auditService.record("DELETE", "document_permissions", id, "SUCCESS");
    }


    private static Object convert(Class<?> target, String field, String raw) {
        try {
            if (target == String.class) return raw;
            if (target == UUID.class) return UUID.fromString(raw);
            if (target == Boolean.class || target == boolean.class) {
                if (!"true".equalsIgnoreCase(raw) && !"false".equalsIgnoreCase(raw))
                    throw new IllegalArgumentException("Expected true or false");
                return Boolean.valueOf(raw);
            }
            if (target == Integer.class || target == int.class) return Integer.valueOf(raw);
            if (target == Long.class || target == long.class) return Long.valueOf(raw);
            if (target == BigDecimal.class) return new BigDecimal(raw);
            if (target == LocalDate.class) return LocalDate.parse(raw);
            if (target == Instant.class) return Instant.parse(raw);
        } catch (RuntimeException ex) {
            throw new BadRequestException("Invalid value for filter '" + field + "': " + raw);
        }
        throw new BadRequestException("Filtering by '" + field + "' is not supported");
    }
}
