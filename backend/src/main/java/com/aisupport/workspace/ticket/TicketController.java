package com.aisupport.workspace.ticket;

import java.net.URI;
import java.util.List;

import com.aisupport.workspace.common.paging.PageResponse;
import com.aisupport.workspace.security.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tickets and messages (API_DOCUMENTATION.md, "Tickets"), plus a customer's tickets. Both roles; per-ticket
 * access is enforced by {@link TicketService}.
 */
@RestController
@RequestMapping("/api/v1")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT_AGENT')")
class TicketController {

    private final TicketService ticketService;

    TicketController(TicketService ticketService) {
        this.ticketService = ticketService;
    }

    @GetMapping("/tickets")
    PageResponse<TicketResponse> list(@RequestParam(required = false) TicketStatus status,
                                      @RequestParam(required = false) TicketPriority priority,
                                      @RequestParam(required = false) TicketCategory category,
                                      @RequestParam(required = false) String assignee,
                                      @RequestParam(required = false) String q,
                                      Pageable pageable,
                                      @AuthenticationPrincipal AuthenticatedUser caller) {
        return ticketService.list(new TicketFilter(status, priority, category, assignee, null, q), pageable, caller);
    }

    @PostMapping("/tickets")
    ResponseEntity<TicketResponse> create(@Valid @RequestBody TicketRequests.Create request,
                                          @AuthenticationPrincipal AuthenticatedUser caller) {
        TicketResponse created = ticketService.create(request, caller);
        return ResponseEntity.created(URI.create("/api/v1/tickets/" + created.id())).body(created);
    }

    @GetMapping("/tickets/{id}")
    TicketResponse get(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser caller) {
        return ticketService.get(id, caller);
    }

    @PatchMapping("/tickets/{id}/status")
    TicketResponse changeStatus(@PathVariable Long id, @Valid @RequestBody TicketRequests.ChangeStatus request,
                                @AuthenticationPrincipal AuthenticatedUser caller) {
        return ticketService.changeStatus(id, request, caller);
    }

    @PatchMapping("/tickets/{id}/assignment")
    TicketResponse assign(@PathVariable Long id, @Valid @RequestBody TicketRequests.Assign request,
                          @AuthenticationPrincipal AuthenticatedUser caller) {
        return ticketService.assign(id, request, caller);
    }

    @PatchMapping("/tickets/{id}/classification")
    TicketResponse overrideClassification(@PathVariable Long id,
                                          @Valid @RequestBody TicketRequests.OverrideClassification request,
                                          @AuthenticationPrincipal AuthenticatedUser caller) {
        return ticketService.overrideClassification(id, request, caller);
    }

    /** 202: the new run happens in the background; poll the ticket for the result. */
    @PostMapping("/tickets/{id}/classification/retry")
    ResponseEntity<TicketResponse> retryClassification(@PathVariable Long id,
                                                       @AuthenticationPrincipal AuthenticatedUser caller) {
        return ResponseEntity.accepted().body(ticketService.retryClassification(id, caller));
    }

    @PostMapping("/tickets/{id}/escalate")
    TicketResponse escalate(@PathVariable Long id, @Valid @RequestBody TicketRequests.Escalate request,
                            @AuthenticationPrincipal AuthenticatedUser caller) {
        return ticketService.escalate(id, request, caller);
    }

    @GetMapping("/tickets/{id}/messages")
    List<MessageResponse> messages(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser caller) {
        return ticketService.messages(id, caller);
    }

    @PostMapping("/tickets/{id}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    MessageResponse addMessage(@PathVariable Long id, @Valid @RequestBody TicketRequests.AddMessage request,
                               @AuthenticationPrincipal AuthenticatedUser caller) {
        return ticketService.addMessage(id, request, caller);
    }

    @GetMapping("/customers/{customerId}/tickets")
    PageResponse<TicketResponse> customerTickets(@PathVariable Long customerId, Pageable pageable,
                                                 @AuthenticationPrincipal AuthenticatedUser caller) {
        return ticketService.listForCustomer(customerId, pageable, caller);
    }
}
