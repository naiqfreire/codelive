package com.codeliveapp.codelive_api;

import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import io.jsonwebtoken.Jwts;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class CodeliveApiApplicationTests {

	private static final String ACCESS_SECRET = Base64.getEncoder()
			.encodeToString(Jwts.SIG.HS256.key().build().getEncoded());
	private static final String REFRESH_SECRET = Base64.getEncoder()
			.encodeToString(Jwts.SIG.HS256.key().build().getEncoded());

	@DynamicPropertySource
	static void secrets(DynamicPropertyRegistry registry) {
		registry.add("app.security.jwt.access-secret", () -> ACCESS_SECRET);
		registry.add("app.security.jwt.refresh-secret", () -> REFRESH_SECRET);
	}

	@Test
	void contextLoads() {
	}

}
