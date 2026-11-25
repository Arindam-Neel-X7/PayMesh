package com.paymesh;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:postgresql://127.0.0.1:5433/paymesh_test"
})
class PaymeshApplicationTests {

    @Test
    void contextLoads() {
    }
}