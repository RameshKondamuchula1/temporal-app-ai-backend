package com.meenu;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.temporal.test-server.enabled=true",
        "meenu.ai.api-key=test-key",
        "meenu.seller.base-url=http://localhost:8081"
})
class MeenuApplicationTests {

    @Test
    void contextLoads() {
    }
}
