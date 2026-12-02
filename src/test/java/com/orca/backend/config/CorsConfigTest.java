package com.orca.backend.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource("/test-datasource.properties")
class CorsConfigTest {

	private static final String CHECK = "/api/fuel-management/v1/internal-fuel-stations/sensors/igas/check";
	private static final String BODY = "{\"vendor\":\"igas\",\"sensorExternalId\":\"X\"}";

	@Autowired
	private MockMvc mvc;

	@Test
	void frontendDevServerOriginCanMutate() throws Exception {
		mvc.perform(post(CHECK).header("Origin", "http://localhost:4202").header("X-Fuel-Actor", "admin")
				.contentType(MediaType.APPLICATION_JSON).content(BODY))
			.andExpect(status().isNotFound())
			.andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:4202"))
			.andExpect(jsonPath("$.errorCode").value("IgasSensor.NotFound"));
		mvc.perform(options(CHECK).header("Origin", "http://localhost:4202")
				.header("Access-Control-Request-Method", "POST")
				.header("Access-Control-Request-Headers", "content-type,x-fuel-actor"))
			.andExpect(status().isOk())
			.andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:4202"));
		mvc.perform(post(CHECK).header("Origin", "http://localhost:4200")
				.contentType(MediaType.APPLICATION_JSON).content(BODY))
			.andExpect(status().isNotFound());
	}

	@Test
	void unknownOriginIsStillRefused() throws Exception {
		mvc.perform(post(CHECK).header("Origin", "http://evil.example")
				.contentType(MediaType.APPLICATION_JSON).content(BODY))
			.andExpect(status().isForbidden())
			.andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
		mvc.perform(options(CHECK).header("Origin", "http://localhost:4202")
				.header("Access-Control-Request-Method", "POST")
				.header("Access-Control-Request-Headers", "x-unlisted"))
			.andExpect(status().isForbidden());
	}
}
