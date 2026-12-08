package com.aisupport.workspace.knowledge;

import java.util.ArrayList;
import java.util.List;

import com.aisupport.workspace.common.error.UnprocessableContentException;
import com.aisupport.workspace.config.KnowledgeProperties;
import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;
import com.knuddels.jtokkit.api.IntArrayList;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.stereotype.Component;

/**
 * Splits pages into chunks of about {@code chunkSizeTokens} tokens (FR-KB-2) with Spring AI's
 * {@link TokenTextSplitter}, which prefers to cut after a sentence.
 *
 * <p>That splitter has no overlap option, so each chunk after the first on a page is prefixed with the last
 * {@code chunkOverlapTokens} tokens of the previous one, starting at a word boundary. A fact cut in half at a
 * boundary is then still whole in one chunk. Chunks never span two PDF pages, so every citation names one page.
 */
@Component
public class Chunker {

    /** The splitter's own tokenizer; Gemini counts slightly differently, which only shifts sizes a little. */
    private static final Encoding ENCODING = Encodings.newDefaultEncodingRegistry().getEncoding(EncodingType.CL100K_BASE);
    private static final int MIN_CHUNK_SIZE_CHARS = 350;
    private static final int MIN_CHUNK_LENGTH_TO_EMBED = 5;

    private final KnowledgeProperties properties;
    private final TokenTextSplitter splitter;

    public Chunker(KnowledgeProperties properties) {
        this.properties = properties;
        this.splitter = TokenTextSplitter.builder()
                .withChunkSize(properties.chunkSizeTokens())
                .withMinChunkSizeChars(MIN_CHUNK_SIZE_CHARS)
                .withMinChunkLengthToEmbed(MIN_CHUNK_LENGTH_TO_EMBED)
                .withMaxNumChunks(Integer.MAX_VALUE)
                .withKeepSeparator(true)
                .build();
    }

    public List<ChunkDraft> split(List<ExtractedPage> pages) {
        List<ChunkDraft> chunks = new ArrayList<>();
        for (ExtractedPage page : pages) {
            String previous = null;
            for (Document piece : splitter.split(new Document(page.text()))) {
                String text = piece.getText() == null ? "" : piece.getText().strip();
                if (text.isEmpty()) {
                    continue;
                }
                String content = previous == null ? text : overlapFrom(previous) + text;
                chunks.add(new ChunkDraft(chunks.size(), page.pageNumber(), content, ENCODING.countTokens(content)));
                if (chunks.size() > properties.maxChunksPerDocument()) {
                    throw new UnprocessableContentException("The document is too long: the limit is "
                            + properties.maxChunksPerDocument() + " chunks of about " + properties.chunkSizeTokens()
                            + " tokens. Split it into smaller files");
                }
                previous = text;
            }
        }
        return chunks;
    }

    /** The end of the previous chunk, from the first whole word, followed by a line break; or "" if none. */
    String overlapFrom(String previous) {
        int overlap = properties.chunkOverlapTokens();
        IntArrayList tokens = ENCODING.encode(previous);
        if (overlap == 0 || tokens.isEmpty()) {
            return "";
        }
        if (tokens.size() <= overlap) {
            return previous + "\n";
        }
        IntArrayList tail = new IntArrayList(overlap);
        for (int i = tokens.size() - overlap; i < tokens.size(); i++) {
            tail.add(tokens.get(i));
        }
        String text = ENCODING.decode(tail);
        // The cut may land inside a word; start at the next word unless the tail already begins at one.
        if (!text.isEmpty() && !Character.isWhitespace(text.charAt(0))) {
            int space = indexOfWhitespace(text);
            text = space < 0 ? "" : text.substring(space);
        }
        text = text.strip();
        return text.isEmpty() ? "" : text + "\n";
    }

    private static int indexOfWhitespace(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.isWhitespace(text.charAt(i))) {
                return i;
            }
        }
        return -1;
    }
}
