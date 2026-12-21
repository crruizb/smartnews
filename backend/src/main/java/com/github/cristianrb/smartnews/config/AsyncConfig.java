package com.github.cristianrb.smartnews.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

@Configuration
@EnableAsync(proxyTargetClass = true)
public class AsyncConfig {

    public static final String RECOMMENDATIONS_EXECUTOR = "recommendationsExecutor";

    /**
     * Small, bounded pool for LLM re-ranking. It is best-effort: when the queue is
     * full the task is dropped and the user keeps the embedding-based order.
     */
    @Bean(name = RECOMMENDATIONS_EXECUTOR)
    public ThreadPoolTaskExecutor recommendationsExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("recommendations-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.DiscardPolicy());
        return executor;
    }
}
