package com.orca.backend.features.health;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class HealthController {

	@GetMapping("/health")
	public ResponseEntity<Map<String, String>> health() {
		Map<String, String> body = new LinkedHashMap<>();
		body.put("status", "UP");
		body.put("service", "backend");
		body.put("javaVersion", System.getProperty("java.version"));
		body.put("timestamp", Instant.now().toString());
		return ResponseEntity.ok(body);
	}

}
