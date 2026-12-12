package com.aisupport.workspace.draft;

import java.math.BigDecimal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

/**
 * A snapshot of one cited chunk (FR-RAG-5). Title, excerpt and similarity are copied, so the citation still reads
 * correctly after the document changes or is deleted; {@code chunkId} becomes {@code null} then (ON DELETE SET NULL).
 */
@Entity
@Immutable
@Table(name = "draft_citations")
public class DraftCitation {

    /** About 1,000 characters of the chunk, enough to check the claim next to the draft. */
    public static final int MAX_EXCERPT_CHARS = 1000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "draft_id", nullable = false)
    private AiDraft draft;

    @Column(name = "chunk_id")
    private Long chunkId;

    @Column(name = "document_id")
    private Long documentId;

    @Column(name = "document_title", nullable = false, length = 200)
    private String documentTitle;

    @Column(name = "chunk_index", nullable = false)
    private int chunkIndex;

    @Column(name = "page_number")
    private Integer pageNumber;

    @Column(nullable = false)
    private String excerpt;

    @Column(nullable = false, precision = 4, scale = 3)
    private BigDecimal similarity;

    /** The {@code [n]} in the draft text. Not called {@code rank}: that is a function name in HQL. */
    @Column(name = "rank", nullable = false)
    private int citationRank;

    protected DraftCitation() {
    }

    public DraftCitation(long chunkId, long documentId, String documentTitle, int chunkIndex, Integer pageNumber,
                         String content, double similarity) {
        this.chunkId = chunkId;
        this.documentId = documentId;
        this.documentTitle = documentTitle.length() > 200 ? documentTitle.substring(0, 200) : documentTitle;
        this.chunkIndex = chunkIndex;
        this.pageNumber = pageNumber;
        this.excerpt = content.length() <= MAX_EXCERPT_CHARS
                ? content : content.substring(0, MAX_EXCERPT_CHARS).stripTrailing() + " …";
        this.similarity = AiDraft.score(similarity);
    }

    void attachTo(AiDraft draft, int rank) {
        this.draft = draft;
        this.citationRank = rank;
    }

    public Long getId() {
        return id;
    }

    public Long getChunkId() {
        return chunkId;
    }

    public Long getDocumentId() {
        return documentId;
    }

    public String getDocumentTitle() {
        return documentTitle;
    }

    public int getChunkIndex() {
        return chunkIndex;
    }

    public Integer getPageNumber() {
        return pageNumber;
    }

    public String getExcerpt() {
        return excerpt;
    }

    public BigDecimal getSimilarity() {
        return similarity;
    }

    public int getRank() {
        return citationRank;
    }
}
