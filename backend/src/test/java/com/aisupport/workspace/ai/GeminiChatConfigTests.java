package com.aisupport.workspace.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.aisupport.workspace.config.AiProperties;
import com.google.genai.Client;
import org.junit.jupiter.api.Test;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.model.google.genai.autoconfigure.chat.GoogleGenAiChatAutoConfiguration;
import org.springframework.ai.model.tool.autoconfigure.ToolCallingAutoConfiguration;
import org.springframework.ai.retry.autoconfigure.SpringAiRetryAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** Task 6.2's wiring: our Gemini client (API key + timeout) replaces Spring AI's, and a missing key is clear. */
class GeminiChatConfigTests {

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(AiProperties.class)
    static class Properties {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Properties.class, GeminiChatConfig.class)
            .withConfiguration(AutoConfigurations.of(GoogleGenAiChatAutoConfiguration.class,
                    ToolCallingAutoConfiguration.class, SpringAiRetryAutoConfiguration.class));

    @Test
    void ourClientFeedsSpringAisChatModel() {
        runner.withPropertyValues("app.ai.api-key=test-key-not-real",
                        "spring.ai.google.genai.chat.model=gemini-3.5-flash-lite")
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(Client.class).hasSingleBean(GoogleGenAiChatModel.class);
                    assertThat(context.getBean(Client.class).apiKey()).isEqualTo("test-key-not-real");
                });
    }

    @Test
    void missingKeyStopsStartupWithAClearMessage() {
        runner.run(context -> assertThat(context).hasFailed()
                .getFailure().rootCause().hasMessageStartingWith("AI_PROVIDER_API_KEY is not set"));
    }

    @Test
    void chatNoneSwitchesItOff() {
        runner.withPropertyValues("spring.ai.model.chat=none")
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(Client.class));
    }
}
