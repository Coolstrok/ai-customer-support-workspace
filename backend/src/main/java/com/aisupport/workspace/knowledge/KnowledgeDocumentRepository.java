package com.aisupport.workspace.knowledge;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface KnowledgeDocumentRepository extends JpaRepository<KnowledgeDocument, Long> {

    boolean existsByChecksumSha256(String checksumSha256);

    @EntityGraph(attributePaths = "uploadedBy")
    Optional<KnowledgeDocument> findWithUploaderById(Long id);

    /** Row lock, so the worker, a reprocess and startup recovery never change the same document at once. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from KnowledgeDocument d where d.id = :id")
    Optional<KnowledgeDocument> findForUpdate(@Param("id") Long id);

    @EntityGraph(attributePaths = "uploadedBy")
    @Query("""
            select d from KnowledgeDocument d
            where (:status is null or d.status = :status)
              and (:pattern is null or lower(d.title) like :pattern escape '\\')""")
    Page<KnowledgeDocument> search(@Param("status") DocumentStatus status, @Param("pattern") String pattern,
                                   Pageable pageable);

    @Query("select d.id from KnowledgeDocument d where d.status in :statuses order by d.id")
    List<Long> findIdsByStatusIn(@Param("statuses") List<DocumentStatus> statuses);
}
