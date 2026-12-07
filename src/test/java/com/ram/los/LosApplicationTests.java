package com.ram.los;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class LosApplicationTests {

    @Test
    void contextLoads() {
        // migrations + config validation + all beans start cleanly
    }
}