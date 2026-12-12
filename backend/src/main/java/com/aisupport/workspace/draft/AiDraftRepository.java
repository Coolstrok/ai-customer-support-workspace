package com.aisupport.workspace.draft;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AiDraftRepository extends JpaRepository<AiDraft, Long> {

    /** History, newest first, with what the response needs in one query. */
    @EntityGraph(attributePaths = {"requestedBy", "citations"})
    List<AiDraft> findByTicketIdOrderByCreatedAtDescIdDesc(Long ticketId);

    @EntityGraph(attributePaths = {"ticket", "requestedBy", "citations"})
    Optional<AiDraft> findWithDetailsById(Long id);

    /** At most one, guaranteed by {@code uq_ai_drafts_open_per_ticket}. */
    Optional<AiDraft> findByTicketIdAndStatusIn(Long ticketId, Collection<DraftStatus> statuses);
}
