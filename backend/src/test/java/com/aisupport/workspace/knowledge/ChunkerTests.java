package com.aisupport.workspace.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.aisupport.workspace.common.error.UnprocessableContentException;
import com.aisupport.workspace.config.KnowledgeProperties;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

/** Task 5.5: chunk count, overlap, order and page metadata. */
class ChunkerTests {

    private static Chunker chunker(int size, int overlap, int maxChunks) {
        return new Chunker(new KnowledgeProperties(DataSize.ofMegabytes(10), size, overlap, maxChunks, 50));
    }

    private static String sentences(String topic, int count) {
        return IntStream.rangeClosed(1, count)
                .mapToObj(i -> "Rule " + i + " about " + topic + " says the agent must check the order first.")
                .collect(Collectors.joining(" "));
    }

    @Test
    void shortTextIsOneChunk() {
        List<ChunkDraft> chunks = chunker(500, 50, 10).split(List.of(new ExtractedPage(null, "Refunds take 5 days.")));

        assertThat(chunks).singleElement().satisfies(chunk -> {
            assertThat(chunk.index()).isZero();
            assertThat(chunk.pageNumber()).isNull();
            assertThat(chunk.content()).isEqualTo("Refunds take 5 days.");
            assertThat(chunk.tokenCount()).isBetween(5, 8);
        });
    }

    @Test
    void longTextIsSplitIntoBoundedChunksThatOverlap() {
        String text = sentences("refunds", 120);  // about 2,000 tokens

        List<ChunkDraft> chunks = chunker(200, 30, 100).split(List.of(new ExtractedPage(null, text)));

        assertThat(chunks).hasSizeBetween(9, 14);
        assertThat(chunks).extracting(ChunkDraft::index).containsExactlyElementsOf(
                IntStream.range(0, chunks.size()).boxed().toList());
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.tokenCount()).isBetween(1, 200 + 30 + 5));
        for (int i = 1; i < chunks.size(); i++) {
            String overlap = chunks.get(i).content().substring(0, chunks.get(i).content().indexOf('\n'));
            assertThat(overlap.split(" ")).as("overlap of chunk %d", i).hasSizeBetween(10, 31);
            assertThat(chunks.get(i - 1).content()).as("chunk %d ends with the overlap", i - 1).endsWith(overlap);
        }
        // Without the overlap prefixes, the chunks are the original text, in order, with nothing lost.
        String rejoined = chunks.stream()
                .map(chunk -> chunk.index() == 0 ? chunk.content() : chunk.content().substring(chunk.content().indexOf('\n') + 1))
                .collect(Collectors.joining(" "));
        assertThat(rejoined.replaceAll("\\s+", " ")).isEqualTo(text);
    }

    @Test
    void chunksNeverSpanPagesAndKeepTheirPageNumber() {
        List<ChunkDraft> chunks = chunker(200, 30, 100).split(List.of(
                new ExtractedPage(1, sentences("refunds", 40)),
                new ExtractedPage(2, "Shipping is free over 50 euros.")));

        ChunkDraft last = chunks.getLast();
        assertThat(last.pageNumber()).isEqualTo(2);
        assertThat(last.content()).as("no overlap carried over from page 1").isEqualTo("Shipping is free over 50 euros.");
        assertThat(chunks.subList(0, chunks.size() - 1)).allSatisfy(chunk -> assertThat(chunk.pageNumber()).isEqualTo(1));
    }

    @Test
    void zeroOverlapAddsNothing() {
        List<ChunkDraft> chunks = chunker(100, 0, 100).split(List.of(new ExtractedPage(null, sentences("x", 30))));

        assertThat(chunks).hasSizeGreaterThan(2).allSatisfy(chunk -> assertThat(chunk.content()).doesNotContain("\n"));
    }

    @Test
    void documentOverTheChunkLimitIsRefused() {
        assertThatThrownBy(() -> chunker(100, 10, 3).split(List.of(new ExtractedPage(null, sentences("x", 100)))))
                .isInstanceOf(UnprocessableContentException.class)
                .hasMessageStartingWith("The document is too long: the limit is 3 chunks");
    }
}
