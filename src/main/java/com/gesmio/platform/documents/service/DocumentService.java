package com.gesmio.platform.documents.service;


import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.documents.entity.Document;
import com.gesmio.platform.documents.repository.DocumentRepository;
import com.gesmio.platform.documents.repository.DocumentPermissionRepository;
import com.gesmio.platform.authorization.repository.UserRoleRepository;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import com.gesmio.platform.employees.entity.Employee;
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

/** Entity-specific CRUD implementation for Document. */
@Service
@Transactional
public class DocumentService {

    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    private static final Set<String> ALLOWED_FILTERS = Set.of("ownerEmployeeId", "title", "fileName", "storageKey", "mimeType", "fileSize", "visibility", "status");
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

    private final DocumentRepository repository;
    private final AuditService auditService;
    private final DocumentPermissionRepository permissions;
    private final UserRoleRepository userRoles;
    private final EmployeeRepository employees;

    public DocumentService(DocumentRepository repository, AuditService auditService,
                           DocumentPermissionRepository permissions, UserRoleRepository userRoles,
                           EmployeeRepository employees) {
        this.repository = repository;
        this.auditService = auditService;
        this.permissions = permissions;
        this.userRoles = userRoles;
        this.employees = employees;
    }

    private UUID currentEmployeeId() {
        return employees.findByUserId(SecurityUtils.currentUserId()).map(Employee::getId).orElse(null);
    }

    private boolean canAccess(Document document, Set<String> levels) {
        if (SecurityUtils.isPrivileged()) return true;
        UUID userId = SecurityUtils.currentUserId();
        if ("DELETED".equalsIgnoreCase(document.getStatus())) return false;
        if (userId.equals(document.getUploadedBy())) return true;
        if ("PUBLIC".equalsIgnoreCase(document.getVisibility()) && levels.contains("VIEW")) return true;
        if ("INTERNAL".equalsIgnoreCase(document.getVisibility()) && levels.contains("VIEW")) return true;
        UUID employeeId = currentEmployeeId();
        if (employeeId != null && employeeId.equals(document.getOwnerEmployeeId())) return true;
        if (permissions.existsByDocumentIdAndUserIdAndPermissionLevelInAndRevokedAtIsNull(document.getId(), userId, levels)) return true;
        return userRoles.findByUserIdAndRevokedAtIsNull(userId).stream()
                .filter(ur -> "GLOBAL".equalsIgnoreCase(ur.getScopeType()))
                .anyMatch(ur -> permissions.existsByDocumentIdAndRoleIdAndPermissionLevelInAndRevokedAtIsNull(document.getId(), ur.getRoleId(), levels));
    }

    public void assertManageAccess(UUID id) { requireAccess(id, Set.of("MANAGE")); }

    private Document requireAccess(UUID id, Set<String> levels) {
        Document document = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("documents not found: " + id));
        if (!canAccess(document, levels)) throw new org.springframework.security.access.AccessDeniedException("You do not have access to this document");
        return document;
    }

    private Specification<Document> accessSpecification() {
        if (SecurityUtils.isPrivileged()) return (root, query, cb) -> cb.conjunction();
        UUID userId = SecurityUtils.currentUserId();
        UUID employeeId = currentEmployeeId();
        List<UUID> roleIds = userRoles.findByUserIdAndRevokedAtIsNull(userId).stream()
                .filter(ur -> "GLOBAL".equalsIgnoreCase(ur.getScopeType())).map(ur -> ur.getRoleId()).toList();
        return (root, query, cb) -> {
            List<Predicate> allowed = new ArrayList<>();
            allowed.add(cb.equal(cb.upper(root.get("visibility")), "PUBLIC"));
            allowed.add(cb.equal(cb.upper(root.get("visibility")), "INTERNAL"));
            allowed.add(cb.equal(root.get("uploadedBy"), userId));
            if (employeeId != null) allowed.add(cb.equal(root.get("ownerEmployeeId"), employeeId));
            if (!roleIds.isEmpty()) {
                var sub = query.subquery(Long.class);
                var rp = sub.from(com.gesmio.platform.documents.entity.DocumentPermission.class);
                sub.select(cb.literal(1L)).where(cb.equal(rp.get("documentId"), root.get("id")),
                        rp.get("roleId").in(roleIds), cb.isNull(rp.get("revokedAt")),
                        cb.upper(rp.get("permissionLevel")).in("VIEW", "DOWNLOAD", "EDIT", "MANAGE"));
                allowed.add(cb.exists(sub));
            }
            var userSub = query.subquery(Long.class);
            var up = userSub.from(com.gesmio.platform.documents.entity.DocumentPermission.class);
            userSub.select(cb.literal(1L)).where(cb.equal(up.get("documentId"), root.get("id")),
                    cb.equal(up.get("userId"), userId), cb.isNull(up.get("revokedAt")));
            allowed.add(cb.exists(userSub));
            return cb.and(cb.notEqual(cb.upper(root.get("status")), "DELETED"), cb.or(allowed.toArray(new Predicate[0])));
        };
    }

    @Transactional(readOnly = true)
    public PageResponse<Document> list(Map<String, String> filters, Pageable pageable) {
        QueryRequestGuard.validate(Document.class, filters, pageable);
        Map<String, String> safeFilters = filters == null ? Map.of() : filters;
        Specification<Document> spec = (root, query, cb) -> {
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
        spec = spec.and(accessSpecification());
        Page<Document> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public Document get(UUID id) {
        return requireAccess(id, Set.of("VIEW", "DOWNLOAD", "EDIT", "MANAGE"));
    }

    public Document create(Document entity) {
        if (entity == null) throw new BadRequestException("Document is required");
        entity.setId(null);
        UUID currentUser = SecurityUtils.currentUserId();
        entity.setUploadedBy(currentUser);
        if (!SecurityUtils.isPrivileged()) {
            UUID employeeId = currentEmployeeId();
            if (entity.getOwnerEmployeeId() != null && !entity.getOwnerEmployeeId().equals(employeeId))
                throw new org.springframework.security.access.AccessDeniedException("Cannot create a document for another employee");
            entity.setOwnerEmployeeId(employeeId);
            entity.setVisibility("PRIVATE");
        }
        if (entity.getTitle() == null || entity.getTitle().isBlank()) throw new BadRequestException("Document title is required");
        if (entity.getStorageKey() == null || entity.getStorageKey().isBlank()) throw new BadRequestException("Storage key is required");
        if (entity.getFileSize() != null && entity.getFileSize() < 0) throw new BadRequestException("File size cannot be negative");
        entity.setTitle(entity.getTitle().trim());
        entity.setVisibility(entity.getVisibility() == null ? "PRIVATE" : entity.getVisibility().trim().toUpperCase(java.util.Locale.ROOT));
        entity.setStatus(entity.getStatus() == null ? "ACTIVE" : entity.getStatus().trim().toUpperCase(java.util.Locale.ROOT));
        if (!Set.of("PRIVATE", "INTERNAL", "PUBLIC").contains(entity.getVisibility())) throw new BadRequestException("Unsupported document visibility");
        if (!Set.of("ACTIVE", "ARCHIVED", "DELETED").contains(entity.getStatus())) throw new BadRequestException("Unsupported document status");
        Document saved = repository.save(entity);
        auditService.record("CREATE", "documents", saved.getId(), "SUCCESS");
        return saved;
    }

    public Document update(UUID id, Document patch) {
        if (patch == null) throw new BadRequestException("Document update is required");
        Document existing = requireAccess(id, Set.of("EDIT", "MANAGE"));
        if (patch.getTitle() != null) { if (patch.getTitle().isBlank()) throw new BadRequestException("Document title cannot be empty"); existing.setTitle(patch.getTitle().trim()); }
        if (patch.getFileName() != null) existing.setFileName(patch.getFileName().trim());
        if (patch.getMimeType() != null) existing.setMimeType(patch.getMimeType().trim());
        if (patch.getFileSize() != null) { if (patch.getFileSize() < 0) throw new BadRequestException("File size cannot be negative"); existing.setFileSize(patch.getFileSize()); }
        if (patch.getVisibility() != null) {
            String v = patch.getVisibility().trim().toUpperCase(java.util.Locale.ROOT);
            if (!Set.of("PRIVATE", "INTERNAL", "PUBLIC").contains(v)) throw new BadRequestException("Unsupported document visibility");
            if ("PUBLIC".equals(v) && !SecurityUtils.isPrivileged())
                throw new org.springframework.security.access.AccessDeniedException("Only administrators or HR can publish a public document");
            existing.setVisibility(v);
        }
        if (patch.getStatus() != null) { String v = patch.getStatus().trim().toUpperCase(java.util.Locale.ROOT); if (!Set.of("ACTIVE", "ARCHIVED", "DELETED").contains(v)) throw new BadRequestException("Unsupported document status"); existing.setStatus(v); }
        Document saved = repository.save(existing);
        auditService.record("UPDATE", "documents", id, "SUCCESS");
        return saved;
    }

    public void delete(UUID id) {
        Document existing = requireAccess(id, Set.of("MANAGE"));
        repository.delete(existing);
        repository.flush();
        auditService.record("DELETE", "documents", id, "SUCCESS");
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
