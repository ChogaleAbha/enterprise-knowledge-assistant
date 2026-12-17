package com.enterprise.knowledgeassistant.ingestion;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.ai.embedding.EmbeddingModel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SpringAiEmbeddingServiceTest {

    @Test
    void embedsInputInOneProviderBatchAndValidatesDimensions() {
        EmbeddingModel model = mock(EmbeddingModel.class);
        float[] vector = new float[SpringAiEmbeddingService.VECTOR_DIMENSIONS];
        when(model.embed(List.of("alpha", "beta"))).thenReturn(List.of(vector, vector));

        SpringAiEmbeddingService service = serviceWith(model);

        assertThat(service.embed(List.of("alpha", "beta"))).containsExactly(vector, vector);
    }

    @Test
    void reportsProviderFailureAndWrongDimensionsWithoutLeakingProviderDetails() {
        EmbeddingModel model = mock(EmbeddingModel.class);
        when(model.embed(List.of("sensitive source text")))
                .thenThrow(new IllegalStateException("provider secret details"));
        SpringAiEmbeddingService service = serviceWith(model);

        assertThatThrownBy(() -> service.embed(List.of("sensitive source text")))
                .isInstanceOf(EmbeddingProviderException.class)
                .hasMessage("Embedding provider request failed")
                .hasRootCauseMessage("provider secret details");

        when(model.embed(List.of("short vector"))).thenReturn(List.of(new float[8]));
        assertThatThrownBy(() -> service.embed(List.of("short vector")))
                .isInstanceOf(EmbeddingProviderException.class)
                .hasMessage("Embedding dimensions do not match the database vector column");
    }

    @Test
    void failsClearlyWhenNoRealEmbeddingProviderIsConfigured() {
        ObjectProvider<EmbeddingModel> provider = new StaticListableBeanFactory()
                .getBeanProvider(EmbeddingModel.class);

        assertThatThrownBy(() -> new SpringAiEmbeddingService(provider).embed(List.of("text")))
                .isInstanceOf(EmbeddingProviderException.class)
                .hasMessageContaining("Embedding provider is not configured");
    }

    private SpringAiEmbeddingService serviceWith(EmbeddingModel model) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("embeddingModel", model);
        return new SpringAiEmbeddingService(beans.getBeanProvider(EmbeddingModel.class));
    }
}
