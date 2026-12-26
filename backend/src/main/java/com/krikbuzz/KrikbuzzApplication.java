package com.krikbuzz;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@EnableAsync
@EnableScheduling
@SpringBootApplication
public class KrikbuzzApplication {
    @Bean(name="taskExecutor")
    public TaskExecutor taskExecutor(){
        var executor=new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);executor.setMaxPoolSize(8);executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("gemini-async-");executor.initialize();return executor;
    }
    public static void main(String[] args) {
        SpringApplication.run(KrikbuzzApplication.class, args);
    }
}
