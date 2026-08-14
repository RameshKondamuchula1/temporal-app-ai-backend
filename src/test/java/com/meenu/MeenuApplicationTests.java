package com.meenu;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.temporal.test-server.enabled=true",
        "meenu.ai.provider=openai",
        "meenu.ai.api-key=test-key",
        "meenu.ai.model-name=gpt-4o-mini",
        "meenu.seller.base-url=http://localhost:8081"
})
class MeenuApplicationTests {

    @Test
    void contextLoads() {
    }
}
