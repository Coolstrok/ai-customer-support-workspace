package com.aisupport.workspace.ai;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.core.io.ClassPathResource;

/**
 * Versioned prompt templates in {@code resources/prompts/} (StringTemplate, {@code {name}} placeholders).
 * The version is part of the file name and is stored with every AI result.
 */
public final class Prompts {

    private static final Map<String, PromptTemplate> CACHE = new ConcurrentHashMap<>();

    private Prompts() {
    }

    /** Renders {@code prompts/<name>.st}. Every placeholder must have a value. */
    public static String render(String name, Map<String, Object> values) {
        return CACHE.computeIfAbsent(name, key -> new PromptTemplate(new ClassPathResource("prompts/" + key + ".st")))
                .render(values);
    }
}
