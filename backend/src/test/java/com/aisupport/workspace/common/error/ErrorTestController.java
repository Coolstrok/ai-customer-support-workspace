package com.aisupport.workspace.common.error;

import com.aisupport.workspace.ticket.Ticket;
import com.aisupport.workspace.ticket.TicketStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Test-only endpoints that each fail in one specific way. */
@RestController
@RequestMapping("/test/errors")
class ErrorTestController {

    record CreateRequest(@NotBlank String subject, @NotBlank @Email String email, @Size(max = 10) String phone) {
    }

    @GetMapping("/not-found")
    void notFound() {
        throw new ResourceNotFoundException("Ticket", 42);
    }

    @GetMapping("/conflict")
    void conflict() {
        throw new ConflictException("A customer with this email already exists");
    }

    @GetMapping("/invalid-transition")
    void invalidTransition() {
        throw InvalidStateTransitionException.between(TicketStatus.CLOSED, TicketStatus.IN_PROGRESS);
    }

    @GetMapping("/forbidden")
    void forbidden() {
        throw new ForbiddenException("Agents can only assign tickets to themselves");
    }

    @GetMapping("/access-denied")
    void accessDenied() {
        throw new AccessDeniedException("internal: hasRole('ADMIN') failed for expression #42");
    }

    @GetMapping("/optimistic-lock")
    void optimisticLock() {
        throw new ObjectOptimisticLockingFailureException(Ticket.class, 42L);
    }

    @GetMapping("/data-integrity")
    void dataIntegrity() {
        throw new DataIntegrityViolationException(
                "duplicate key value violates unique constraint \"uq_users_email\"");
    }

    @GetMapping("/unexpected")
    void unexpected() {
        throw new IllegalStateException("connection to db-internal.example:5432 failed, password=hunter2");
    }

    @GetMapping("/bad-parameter")
    void badParameter() {
        throw new InvalidRequestParameterException("sort", "Cannot sort by 'passwordHash'");
    }

    @PostMapping("/validated")
    CreateRequest validated(@Valid @RequestBody CreateRequest request) {
        return request;
    }

    @GetMapping("/typed/{id}")
    long typed(@PathVariable long id) {
        return id;
    }

    @GetMapping("/param")
    int param(@RequestParam @Min(1) int limit) {
        return limit;
    }
}
