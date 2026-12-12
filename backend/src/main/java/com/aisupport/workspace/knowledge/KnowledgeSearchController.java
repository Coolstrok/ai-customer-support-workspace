package com.aisupport.workspace.knowledge;

import java.util.List;

import com.aisupport.workspace.config.RagProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Knowledge-base search tester (task 6.6): shows what retrieval would give the model for a question, including
 * the near misses below the threshold, so admins can check their documents and calibrate {@code RAG_MIN_SIMILARITY}.
 */
@RestController
@RequestMapping("/api/v1/knowledge/search")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT_AGENT')")
class KnowledgeSearchController {

    static final int EXCERPT_CHARS = 400;

    private final RetrievalService retrieval;
    private final RagProperties properties;

    KnowledgeSearchController(RetrievalService retrieval, RagProperties properties) {
        this.retrieval = retrieval;
        this.properties = properties;
    }

    @PostMapping
    SearchResponse search(@Valid @RequestBody SearchRequest request) {
        int k = request.k() == null ? properties.topK() : request.k();
        RetrievalService.Retrieval result = retrieval.retrieve(request.query(), k);
        return new SearchResponse(result.threshold(), result.matches().stream()
                .map(match -> new SearchHit(match.chunkId(), match.documentId(), match.documentTitle(),
                        match.chunkIndex(), match.pageNumber(), excerpt(match.content()),
                        Math.round(match.similarity() * 1000) / 1000.0, result.isRelevant(match)))
                .toList());
    }

    static String excerpt(String content) {
        return content.length() <= EXCERPT_CHARS ? content : content.substring(0, EXCERPT_CHARS).stripTrailing() + " …";
    }

    record SearchRequest(@NotBlank @Size(max = RetrievalService.MAX_QUERY_CHARS) String query,
                         @Min(1) @Max(RagProperties.MAX_K) Integer k) {
    }

    record SearchResponse(double minSimilarity, List<SearchHit> results) {
    }

    record SearchHit(long chunkId, long documentId, String documentTitle, int chunkIndex, Integer pageNumber,
                     String excerpt, double similarity, boolean relevant) {
    }
}
