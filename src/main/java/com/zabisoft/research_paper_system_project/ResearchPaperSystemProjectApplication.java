package com.zabisoft.research_paper_system_project;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;

@SpringBootApplication
@EnableCaching
public class ResearchPaperSystemProjectApplication {

    public static void main(String[] args) {
        SpringApplication.run(ResearchPaperSystemProjectApplication.class, args);
    }

}
