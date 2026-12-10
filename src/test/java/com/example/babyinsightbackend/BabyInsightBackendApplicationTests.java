package com.example.babyinsightbackend;

import com.example.babyinsightbackend.support.TestJwtSecret;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(properties = "jwt-secret=testkey0testkey0testkey0testkey0testkey0testkey0")
class BabyInsightBackendApplicationTests {

    @DynamicPropertySource
    static void jwtSecret(DynamicPropertyRegistry registry) {
        String secret = TestJwtSecret.randomBase64Key();
        registry.add("JWT_SECRET", () -> secret);
    }

    @Test
    void contextLoads() {
    }

}
