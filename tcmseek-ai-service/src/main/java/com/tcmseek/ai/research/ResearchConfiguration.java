package com.tcmseek.ai.research;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

@Configuration
@EnableScheduling
public class ResearchConfiguration {

    static final int WORKERS = 4;

    @Bean(destroyMethod = "shutdownNow")
    ExecutorService researchWorkerExecutor() {
        return Executors.newFixedThreadPool(WORKERS);
    }

    @Bean(destroyMethod = "shutdownNow")
    ScheduledExecutorService researchStreamExecutor() {
        return Executors.newScheduledThreadPool(2);
    }
}
