package com.enterprise.knowledgeassistant.ingestion;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class DocumentChunkWriter {

    private static final String INSERT_CHUNK = """
            INSERT INTO document_chunks (document_id, chunk_index, content, embedding, metadata)
            VALUES (?, ?, ?, ?::vector, ?::jsonb)
            """;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public DocumentChunkWriter(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void deleteByDocumentId(UUID documentId) {
        jdbcTemplate.update("DELETE FROM document_chunks WHERE document_id = ?", documentId);
    }

    @Transactional
    public void saveBatch(List<EmbeddedTextChunk> chunks) {
        List<ChunkRow> rows = new ArrayList<>(chunks.size());
        try {
            for (EmbeddedTextChunk embeddedChunk : chunks) {
                rows.add(new ChunkRow(
                        embeddedChunk.chunk(),
                        vectorLiteral(embeddedChunk.embedding()),
                        objectMapper.writeValueAsString(embeddedChunk.chunk().metadata())));
            }
        } catch (JsonProcessingException exception) {
            throw new DocumentProcessingException("Document chunk metadata could not be stored", exception);
        }
        jdbcTemplate.batchUpdate(INSERT_CHUNK, rows, rows.size(), (statement, row) -> {
            statement.setObject(1, row.chunk().documentId());
            statement.setInt(2, row.chunk().chunkIndex());
            statement.setString(3, row.chunk().content());
            statement.setString(4, row.embedding());
            statement.setString(5, row.metadata());
        });
    }

    @Transactional(readOnly = true)
    public int countByDocumentId(UUID documentId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM document_chunks WHERE document_id = ?", Integer.class, documentId);
        return count == null ? 0 : count;
    }

    private String vectorLiteral(float[] embedding) {
        StringBuilder vector = new StringBuilder("[");
        for (int index = 0; index < embedding.length; index++) {
            if (index > 0) {
                vector.append(',');
            }
            vector.append(Float.toString(embedding[index]));
        }
        return vector.append(']').toString();
    }

    private record ChunkRow(TextChunk chunk, String embedding, String metadata) {
    }
}
