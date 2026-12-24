package com.tcmseek.tcmseekagentservice;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
        "spring.cloud.nacos.discovery.enabled=false",
        "spring.cloud.nacos.discovery.register-enabled=false",
        "spring.datasource.url=jdbc:mysql://127.0.0.1:1/test",
        "spring.datasource.hikari.minimum-idle=0",
        "spring.datasource.hikari.initialization-fail-timeout=-1",
        "tcmseek.agent.postgres.url=jdbc:postgresql://127.0.0.1:1/test",
        "tcmseek.agent.postgres.hikari.minimum-idle=0",
        "tcmseek.agent.postgres.hikari.initialization-fail-timeout=-1",
        "tcmseek.agent.conversation.persistence-enabled=false",
        "tcmseek.agent.cache.enabled=false",
        "tcmseek.llm.deepseek.api-key=test-only",
        "tcmseek.llm.qwen.api-key=test-only",
        "tcmseek.neo4j.uri=bolt://127.0.0.1:1",
        "tcmseek.neo4j.username=test",
        "tcmseek.neo4j.password=test-only"
})
class TcmseekAgentServiceApplicationTests {

    @Test
    void contextLoads() {
    }

}
