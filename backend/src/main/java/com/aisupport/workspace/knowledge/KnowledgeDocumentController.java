package com.aisupport.workspace.knowledge;

import java.net.URI;

import com.aisupport.workspace.common.paging.PageResponse;
import com.aisupport.workspace.security.AuthenticatedUser;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Knowledge base (API_DOCUMENTATION.md, "Knowledge base"). Everyone can read; only admins change (FR-KB-4).
 * A method-level {@code @PreAuthorize} replaces the class-level one.
 */
@RestController
@RequestMapping("/api/v1/knowledge/documents")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT_AGENT')")
class KnowledgeDocumentController {

    private final KnowledgeDocumentService service;

    KnowledgeDocumentController(KnowledgeDocumentService service) {
        this.service = service;
    }

    /** 202: the document is stored and chunked; embedding continues in the background. */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    ResponseEntity<DocumentResponse> upload(@RequestPart("file") MultipartFile file,
                                            @RequestParam @NotBlank @Size(max = 200) String title,
                                            @AuthenticationPrincipal AuthenticatedUser caller) {
        DocumentResponse created = service.upload(title, file, caller);
        return ResponseEntity.accepted().location(location(created.id())).body(created);
    }

    @GetMapping
    PageResponse<DocumentResponse> list(@RequestParam(required = false) DocumentStatus status,
                                        @RequestParam(required = false) String q, Pageable pageable) {
        return service.list(status, q, pageable);
    }

    @GetMapping("/{id}")
    DocumentResponse get(@PathVariable Long id) {
        return service.get(id);
    }

    @GetMapping("/{id}/chunks")
    PageResponse<StoredChunk> chunks(@PathVariable Long id, Pageable pageable) {
        return service.chunks(id, pageable);
    }

    @PostMapping("/{id}/reprocess")
    @PreAuthorize("hasRole('ADMIN')")
    ResponseEntity<DocumentResponse> reprocess(@PathVariable Long id) {
        return ResponseEntity.accepted().location(location(id)).body(service.reprocess(id));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    ResponseEntity<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }

    private static URI location(Long id) {
        return URI.create("/api/v1/knowledge/documents/" + id);
    }
}
