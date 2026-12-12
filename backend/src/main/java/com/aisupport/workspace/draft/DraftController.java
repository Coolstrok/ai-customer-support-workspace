package com.aisupport.workspace.draft;

import java.net.URI;
import java.util.List;

import com.aisupport.workspace.security.AuthenticatedUser;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** AI drafts (API_DOCUMENTATION.md, "AI drafts & approval"). Ticket access rules apply: an agent sees only theirs. */
@RestController
@RequestMapping("/api/v1")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT_AGENT')")
class DraftController {

    private final DraftService service;

    DraftController(DraftService service) {
        this.service = service;
    }

    /** Synchronous: waits for retrieval and the model (at most {@code app.ai.chat.timeout}). */
    @PostMapping("/tickets/{ticketId}/drafts")
    ResponseEntity<DraftResponse> generate(@PathVariable Long ticketId,
                                           @AuthenticationPrincipal AuthenticatedUser caller) {
        DraftResponse draft = service.generate(ticketId, caller);
        return ResponseEntity.created(URI.create("/api/v1/drafts/" + draft.id())).body(draft);
    }

    @GetMapping("/tickets/{ticketId}/drafts")
    List<DraftResponse> history(@PathVariable Long ticketId, @AuthenticationPrincipal AuthenticatedUser caller) {
        return service.history(ticketId, caller);
    }

    @GetMapping("/drafts/{id}")
    DraftResponse get(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser caller) {
        return service.get(id, caller);
    }
}
