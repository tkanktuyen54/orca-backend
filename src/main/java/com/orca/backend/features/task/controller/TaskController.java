package com.orca.backend.features.task.controller;

import java.net.URI;
import java.util.List;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import com.orca.backend.features.task.dto.TaskRequest;
import com.orca.backend.features.task.dto.TaskResponse;
import com.orca.backend.features.task.service.TaskService;

@RestController
@RequestMapping("/api/tasks")
class TaskController {

	private final TaskService tasks;

	TaskController(TaskService tasks) {
		this.tasks = tasks;
	}

	@GetMapping
	List<TaskResponse> list() {
		return tasks.list();
	}

	@GetMapping("/{id}")
	TaskResponse get(@PathVariable long id) {
		return tasks.get(id);
	}

	@PostMapping
	ResponseEntity<TaskResponse> create(@Valid @RequestBody TaskRequest request) {
		TaskResponse task = tasks.create(request);
		URI location = ServletUriComponentsBuilder.fromCurrentRequestUri()
			.path("/{id}").buildAndExpand(task.id()).toUri();
		return ResponseEntity.created(location).body(task);
	}

	@PutMapping("/{id}")
	TaskResponse update(@PathVariable long id, @Valid @RequestBody TaskRequest request) {
		return tasks.update(id, request);
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@PathVariable long id) {
		tasks.delete(id);
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	ProblemDetail validationFailed(MethodArgumentNotValidException exception) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Task validation failed.");
		List<FieldViolation> violations = exception.getBindingResult().getFieldErrors().stream()
			.map(error -> new FieldViolation(error.getField(), error.getDefaultMessage()))
			.toList();
		problem.setProperty("errors", violations);
		return problem;
	}

	private record FieldViolation(String field, String message) {
	}

}
