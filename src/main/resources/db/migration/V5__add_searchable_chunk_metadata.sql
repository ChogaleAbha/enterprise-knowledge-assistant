UPDATE document_chunks AS chunk
SET metadata = chunk.metadata || jsonb_build_object(
    'ownerId', document.owner_id::text,
    'documentId', document.id::text,
    'documentName', document.original_filename,
    'chunkIndex', chunk.chunk_index,
    'documentStatus', document.status
)
FROM documents AS document
WHERE document.id = chunk.document_id;

CREATE INDEX idx_document_chunks_metadata
    ON document_chunks USING GIN (metadata jsonb_path_ops);
