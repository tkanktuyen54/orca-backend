package com.orca.backend.features.task.service;

import java.util.List;

import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.orca.backend.features.task.dto.TaskRequest;
import com.orca.backend.features.task.dto.TaskResponse;
import com.orca.backend.features.task.entity.Task;
import com.orca.backend.features.task.repository.TaskRepository;

@Service
@Transactional(readOnly = true)
public class TaskService {

	private final TaskRepository tasks;

	TaskService(TaskRepository tasks) {
		this.tasks = tasks;
	}

	public List<TaskResponse> list() {
		return tasks.findAll(Sort.by("id")).stream().map(TaskResponse::from).toList();
	}

	public TaskResponse get(long id) {
		return tasks.findById(id).map(TaskResponse::from).orElseThrow(() -> notFound(id));
	}

	@Transactional
	public TaskResponse create(TaskRequest request) {
		Task task = new Task(request.title(), request.completed());
		return TaskResponse.from(tasks.save(task));
	}

	@Transactional
	public TaskResponse update(long id, TaskRequest request) {
		Task task = tasks.findTaskById(id).orElseThrow(() -> notFound(id));
		task.update(request.title(), request.completed());
		return TaskResponse.from(task);
	}

	@Transactional
	public void delete(long id) {
		Task task = tasks.findTaskById(id).orElseThrow(() -> notFound(id));
		tasks.delete(task);
	}

	private ResponseStatusException notFound(long id) {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, "Task %d was not found".formatted(id));
	}

}
