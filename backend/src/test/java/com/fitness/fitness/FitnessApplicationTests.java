package com.fitness.fitness;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "fitness.report-recovery.initial-delay-ms=3600000")
class FitnessApplicationTests {

	@Test
	void contextLoads() {
	}

}
