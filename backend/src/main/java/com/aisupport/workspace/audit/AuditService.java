package com.aisupport.workspace.audit;

import java.util.Map;

import com.aisupport.workspace.common.ClientIp;
import com.aisupport.workspace.security.AuthenticatedUser;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Writes audit entries (FR-AUD-1, -2). Called from services, inside their transaction, so an entry is stored
 * exactly when the change it describes is. A caller without a transaction (login) gets one of its own, which
 * is how failed logins are kept even though the request fails.
 *
 * <p>Details must never contain secrets or passwords (FR-AUD-2); callers pass only the fields that changed.
 */
@Service
public class AuditService {

    private final AuditLogRepository repository;
    private final ObjectMapper objectMapper;

    public AuditService(AuditLogRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    /** By the signed-in user (or SYSTEM when there is none), from the current request's IP. */
    @Transactional
    public void record(AuditAction action, String entityType, Long entityId, Map<String, ?> details) {
        AuthenticatedUser user = currentUser();
        recordAs(user != null ? ActorType.USER : ActorType.SYSTEM, user != null ? user.id() : null,
                action, entityType, entityId, details);
    }

    /** With an explicit actor, e.g. a login, where nobody is signed in yet. */
    @Transactional
    public void recordAs(ActorType actorType, Long actorUserId, AuditAction action, String entityType, Long entityId,
                         Map<String, ?> details) {
        String json = details == null || details.isEmpty() ? null : objectMapper.writeValueAsString(details);
        repository.save(new AuditLog(actorType, actorUserId, action.name(), entityType, entityId, json,
                ClientIp.current()));
    }

    private static AuthenticatedUser currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user ? user : null;
    }
}
