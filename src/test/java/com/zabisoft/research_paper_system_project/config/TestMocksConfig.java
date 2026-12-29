package com.zabisoft.research_paper_system_project.config;

import com.zabisoft.research_paper_system_project.interfaces.EmailService;
import com.zabisoft.research_paper_system_project.interfaces.FileStorageService;
import org.mockito.Mockito;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.RedisTemplate;

@TestConfiguration
public class TestMocksConfig {

    @Bean
    FileStorageService fileStorageService() {
        return Mockito.mock(FileStorageService.class);
    }

    @Bean
    EmailService emailService() {
        return Mockito.mock(EmailService.class);
    }

    @Bean
    @SuppressWarnings("unchecked")
    RedisTemplate<String, Object> redisTemplate() {
        return Mockito.mock(RedisTemplate.class);
    }
}