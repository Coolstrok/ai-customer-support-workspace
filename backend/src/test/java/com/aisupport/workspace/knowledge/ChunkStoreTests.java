package com.aisupport.workspace.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import com.aisupport.workspace.support.AbstractIntegrationTest;
import com.aisupport.workspace.support.FakeEmbeddingModel;
import com.aisupport.workspace.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

/** Task 5.7 against real pgvector: chunks and vectors go in and come back unchanged. */
@Transactional
class ChunkStoreTests extends AbstractIntegrationTest {

    @Autowired
    private ChunkStore store;

    @Autowired
    private KnowledgeDocumentRepository documents;

    @Autowired
    private TestUsers testUsers;

    private long documentId;

    @BeforeEach
    void setUp() {
        documentId = documents.saveAndFlush(new KnowledgeDocument("Refunds", "refunds.pdf", DocumentType.PDF, 100,
                UploadValidator.sha256(UUID.randomUUID().toString().getBytes()), 3, testUsers.admin())).getId();
        store.insert(documentId, List.of(
                new ChunkDraft(0, 1, "Refunds take five days.", 6),
                new ChunkDraft(1, 1, "Duplicate charges are refunded automatically.", 7),
                new ChunkDraft(2, 2, "Shipping is free over 50 euros.", 8)));
    }

    @Test
    void newChunksWaitForVectorsInDocumentOrder() {
        assertThat(store.findUnembedded(documentId, 2))
                .extracting(StoredChunk::chunkIndex, StoredChunk::pageNumber, StoredChunk::content)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(0, 1, "Refunds take five days."),
                        org.assertj.core.groups.Tuple.tuple(1, 1, "Duplicate charges are refunded automatically."));
        assertThat(store.countEmbedded(documentId)).isZero();
    }

    @Test
    void vectorsRoundTripExactlyAndOnlyMissingOnesRemain() {
        List<StoredChunk> first = store.findUnembedded(documentId, 2);
        List<float[]> vectors = first.stream().map(chunk -> FakeEmbeddingModel.vectorOf(chunk.content())).toList();
        vectors.get(0)[7] = 1.0E-7f;  // exponent notation must survive the text format too

        store.saveEmbeddings(first, vectors);

        assertThat(store.findEmbedding(first.get(0).id())).hasValueSatisfying(v -> assertThat(v).isEqualTo(vectors.get(0)));
        assertThat(store.findEmbedding(first.get(1).id())).hasValueSatisfying(v -> assertThat(v).isEqualTo(vectors.get(1)));
        assertThat(store.countEmbedded(documentId)).isEqualTo(2);
        assertThat(store.findUnembedded(documentId, 10)).singleElement()
                .extracting(StoredChunk::chunkIndex).isEqualTo(2);
    }

    @Test
    void chunkPagesAreInDocumentOrderWithATotal() {
        Page<StoredChunk> page = store.findByDocument(documentId, PageRequest.of(1, 2));

        assertThat(page.getTotalElements()).isEqualTo(3);
        assertThat(page.getContent()).singleElement().extracting(StoredChunk::chunkIndex).isEqualTo(2);
    }

    @Test
    void vectorLiteralFormat() {
        assertThat(ChunkStore.toVectorLiteral(new float[] {0.5f, -1f, 1.0E-7f})).isEqualTo("[0.5,-1.0,1.0E-7]");
        assertThat(ChunkStore.parseVector("[0.5,-1,1e-07]")).containsExactly(0.5f, -1f, 1.0E-7f);
    }
}
