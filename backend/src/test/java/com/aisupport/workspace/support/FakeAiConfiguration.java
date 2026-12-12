package com.aisupport.workspace.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/** The test profile's AI provider (see application-test.yml). */
@TestConfiguration(proxyBeanMethods = false)
public class FakeAiConfiguration {

    @Bean
    FakeEmbeddingModel fakeEmbeddingModel() {
        return new FakeEmbeddingModel();
    }

    @Bean
    FakeChatModel fakeChatModel() {
        return new FakeChatModel();
    }
}
