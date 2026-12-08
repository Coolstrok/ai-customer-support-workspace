package com.aisupport.workspace.user;

import java.net.URI;
import java.util.List;

import com.aisupport.workspace.common.paging.PageResponse;
import com.aisupport.workspace.security.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** User management (API_DOCUMENTATION.md, "Users"). Admin only, except the agent list for assignment. */
@RestController
@RequestMapping("/api/v1/users")
class UserController {

    private final UserService userService;

    UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    PageResponse<UserResponse> list(@RequestParam(required = false) UserRole role,
                                    @RequestParam(required = false) Boolean active,
                                    Pageable pageable) {
        return userService.list(role, active, pageable);
    }

    /** Any signed-in user: feeds the assignee dropdown. */
    @GetMapping("/agents")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT_AGENT')")
    List<AgentSummary> agents() {
        return userService.activeAgents();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    UserResponse get(@PathVariable Long id) {
        return userService.get(id);
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    ResponseEntity<UserResponse> create(@Valid @RequestBody CreateUserRequest request) {
        UserResponse created = userService.create(request);
        return ResponseEntity.created(URI.create("/api/v1/users/" + created.id())).body(created);
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    UserResponse update(@PathVariable Long id, @Valid @RequestBody UpdateUserRequest request,
                        @AuthenticationPrincipal AuthenticatedUser admin) {
        return userService.update(id, request, admin.id());
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    UserResponse setStatus(@PathVariable Long id, @Valid @RequestBody UpdateUserStatusRequest request,
                           @AuthenticationPrincipal AuthenticatedUser admin) {
        return userService.setActive(id, request.active(), admin.id());
    }
}
