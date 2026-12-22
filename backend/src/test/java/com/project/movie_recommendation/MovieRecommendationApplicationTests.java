package com.project.movie_recommendation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
// Needs a real MySQL: set SPRING_DATASOURCE_URL (CI does) to run it.
@EnabledIfEnvironmentVariable(named = "SPRING_DATASOURCE_URL", matches = ".+")
class MovieRecommendationApplicationTests {

	@Test
	void contextLoads() {
	}

}