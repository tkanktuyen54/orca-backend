package com.orca.backend.features.task;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@TestPropertySource("/test-datasource.properties")
@AutoConfigureMockMvc
class TaskApiTest {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void taskCanBeCreatedReadUpdatedAndDeleted() throws Exception {
		String location = mockMvc.perform(post("/api/tasks")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
					{"title":"Write the README","completed":false}
					"""))
			.andExpect(status().isCreated())
			.andExpect(header().exists(HttpHeaders.LOCATION))
			.andExpect(jsonPath("$.id").isNumber())
			.andExpect(jsonPath("$.title").value("Write the README"))
			.andExpect(jsonPath("$.completed").value(false))
			.andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
		String taskPath = URI.create(location).getPath();

		mockMvc.perform(get(taskPath))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.title").value("Write the README"));

		mockMvc.perform(put(taskPath)
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
					{"title":"Review the README","completed":true}
					"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.title").value("Review the README"))
			.andExpect(jsonPath("$.completed").value(true));

		mockMvc.perform(get("/api/tasks"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].title").value("Review the README"))
			.andExpect(jsonPath("$[0].completed").value(true));

		mockMvc.perform(delete(taskPath)).andExpect(status().isNoContent());
		mockMvc.perform(get(taskPath)).andExpect(status().isNotFound());
		mockMvc.perform(delete(taskPath)).andExpect(status().isNotFound());
	}

	@Test
	void createRejectsBlankTitleAndMissingCompletionFlag() throws Exception {
		mockMvc.perform(post("/api/tasks")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
					{"title":"  "}
					"""))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("title", "completed")));
	}

	@Test
	void updateRejectsOverlongTitle() throws Exception {
		mockMvc.perform(put("/api/tasks/1")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
					{"title":"%s","completed":false}
					""".formatted("x".repeat(121))))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("title"));
	}

}
