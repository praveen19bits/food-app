package com.roulette.food_app;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import com.roulette.food_app.config.TestcontainersConfiguration;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class FoodAppApplicationTests {

	@Test
	void contextLoads() {
	}

}
