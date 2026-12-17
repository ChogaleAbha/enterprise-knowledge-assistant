package com.enterprise.knowledgeassistant.ingestion;

import java.util.List;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Service
public class SpringAiEmbeddingService {

    public static final int VECTOR_DIMENSIONS = 1536;

    private final ObjectProvider<EmbeddingModel> embeddingModels;

    public SpringAiEmbeddingService(ObjectProvider<EmbeddingModel> embeddingModels) {
        this.embeddingModels = embeddingModels;
    }

    public List<float[]> embed(List<String> texts) {
        EmbeddingModel embeddingModel = embeddingModels.getIfAvailable();
        if (embeddingModel == null) {
            throw new EmbeddingProviderException(
                    "Embedding provider is not configured; set EMBEDDING_PROVIDER and its API key", null);
        }

        try {
            List<float[]> embeddings = embeddingModel.embed(texts);
            if (embeddings.size() != texts.size()) {
                throw new EmbeddingProviderException("Embedding provider returned an invalid response", null);
            }
            for (float[] embedding : embeddings) {
                if (embedding == null || embedding.length != VECTOR_DIMENSIONS) {
                    throw new EmbeddingProviderException(
                            "Embedding dimensions do not match the database vector column", null);
                }
                for (float value : embedding) {
                    if (!Float.isFinite(value)) {
                        throw new EmbeddingProviderException("Embedding provider returned an invalid vector", null);
                    }
                }
            }
            return embeddings;
        } catch (EmbeddingProviderException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new EmbeddingProviderException("Embedding provider request failed", exception);
        }
    }
}
