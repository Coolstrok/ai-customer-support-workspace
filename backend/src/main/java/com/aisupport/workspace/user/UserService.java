package com.aisupport.workspace.user;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.aisupport.workspace.audit.AuditAction;
import com.aisupport.workspace.audit.AuditService;
import com.aisupport.workspace.common.EmailAddresses;
import com.aisupport.workspace.common.error.ConflictException;
import com.aisupport.workspace.common.error.InvalidRequestParameterException;
import com.aisupport.workspace.common.error.ResourceNotFoundException;
import com.aisupport.workspace.common.paging.PageResponse;
import com.aisupport.workspace.common.paging.SortAllowlist;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * User management for admins (FR-USR-1..3). Role checks are on the controller; this class enforces the rules
 * that need data:
 * <ul>
 *   <li>Emails are unique, case-insensitively (409).</li>
 *   <li>An admin cannot change their own role or deactivate themselves (409). Together these guarantee that
 *       at least one active admin always remains.</li>
 *   <li>A role change or deactivation revokes the user's existing tokens ({@link User#changeRole},
 *       {@link User#deactivate}).</li>
 *   <li>Every change is audited with what changed, never a password.</li>
 * </ul>
 */
@Service
@Transactional
public class UserService {

    static final SortAllowlist SORTS = SortAllowlist.of(Sort.by(Sort.Direction.DESC, "createdAt"),
            "createdAt", "email", "fullName", "role");

    private static final String ENTITY = "USER";

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;

    public UserService(UserRepository users, PasswordEncoder passwordEncoder, AuditService auditService) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public PageResponse<UserResponse> list(UserRole role, Boolean active, Pageable pageable) {
        return PageResponse.from(users.search(role, active, SORTS.sanitize(pageable)), UserResponse::from);
    }

    @Transactional(readOnly = true)
    public UserResponse get(Long id) {
        return UserResponse.from(find(id));
    }

    @Transactional(readOnly = true)
    public List<AgentSummary> activeAgents() {
        return users.findByRoleAndActiveTrueOrderByFullNameAscIdAsc(UserRole.SUPPORT_AGENT).stream()
                .map(AgentSummary::from).toList();
    }

    public UserResponse create(CreateUserRequest request) {
        String email = EmailAddresses.normalize(request.email());
        if (users.existsByEmail(email)) {
            throw new ConflictException("A user with this email already exists");
        }
        User user = users.save(new User(email, passwordEncoder.encode(request.password()),
                request.fullName().strip(), request.role()));
        auditService.record(AuditAction.USER_CREATED, ENTITY, user.getId(),
                Map.of("email", email, "role", user.getRole().name()));
        return UserResponse.from(user);
    }

    public UserResponse update(Long id, UpdateUserRequest request, Long actingUserId) {
        if (request.fullName() == null && request.role() == null) {
            throw new InvalidRequestParameterException("body", "Provide fullName and/or role");
        }
        User user = find(id);
        Map<String, Object> changes = new LinkedHashMap<>();
        if (request.fullName() != null && !request.fullName().strip().equals(user.getFullName())) {
            changes.put("fullName", Map.of("from", user.getFullName(), "to", request.fullName().strip()));
            user.setFullName(request.fullName().strip());
        }
        if (request.role() != null && request.role() != user.getRole()) {
            if (Objects.equals(id, actingUserId)) {
                throw new ConflictException("Admins cannot change their own role");
            }
            changes.put("role", Map.of("from", user.getRole().name(), "to", request.role().name()));
            user.changeRole(request.role());
        }
        if (!changes.isEmpty()) {
            auditService.record(AuditAction.USER_UPDATED, ENTITY, id, changes);
        }
        return UserResponse.from(user);
    }

    public UserResponse setActive(Long id, boolean active, Long actingUserId) {
        if (!active && Objects.equals(id, actingUserId)) {
            throw new ConflictException("Admins cannot deactivate their own account");
        }
        User user = find(id);
        if (user.isActive() != active) {
            if (active) {
                user.activate();
            } else {
                user.deactivate();
            }
            auditService.record(active ? AuditAction.USER_ACTIVATED : AuditAction.USER_DEACTIVATED, ENTITY, id, null);
        }
        return UserResponse.from(user);
    }

    private User find(Long id) {
        return users.findById(id).orElseThrow(() -> new ResourceNotFoundException("User", id));
    }
}
