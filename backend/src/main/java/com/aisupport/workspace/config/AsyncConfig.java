package com.aisupport.workspace.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Background work. Ingestion gets one thread: the free embedding quota is per minute, so parallel documents
 * would only hit the rate limit sooner, and one thread keeps memory use predictable on a 512 MB instance.
 */
@Configuration(proxyBeanMethods = false)
@EnableAsync
public class AsyncConfig {

    public static final String INGESTION_EXECUTOR = "ingestionExecutor";
    public static final String AI_EXECUTOR = "aiExecutor";

    private static final Logger log = LoggerFactory.getLogger(AsyncConfig.class);

    /**
     * When the queue is full the document is simply not started: it stays {@code UPLOADED}, and an admin's
     * reprocess or the next startup queues it again. Throwing here would fail the request after its commit.
     */
    @Bean(INGESTION_EXECUTOR)
    ThreadPoolTaskExecutor ingestionExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("ingestion-");
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(100);
        executor.setRejectedExecutionHandler((task, pool) ->
                log.warn("Ingestion queue is full; the document stays UPLOADED until it is reprocessed"));
        return executor;
    }

    /**
     * Ticket classification. Two threads: a classification is one short call, and two in parallel stay well
     * inside the free per-minute quota. A rejected task leaves the ticket PENDING; an agent can retry it.
     */
    @Bean(AI_EXECUTOR)
    ThreadPoolTaskExecutor aiExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("ai-");
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(100);
        executor.setRejectedExecutionHandler((task, pool) ->
                log.warn("AI queue is full; the ticket stays PENDING until classification is retried"));
        return executor;
    }
}
