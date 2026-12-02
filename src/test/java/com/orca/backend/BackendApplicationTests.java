package com.orca.backend;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@TestPropertySource("/test-datasource.properties")
class BackendApplicationTests {

	@Test
	void contextLoads() {
	}

}
