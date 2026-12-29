package com.zabisoft.research_paper_system_project;

import com.zabisoft.research_paper_system_project.config.TestMocksConfig;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;


@SpringBootTest
@ActiveProfiles("test")
@Import(TestMocksConfig.class)
class ResearchPaperSystemProjectApplicationTests {

    @Test
    void contextLoads() {
    }

}
