package com.orca.backend.features.task.dto;

import com.orca.backend.features.task.entity.Task;

public record TaskResponse(long id, String title, boolean completed) {

	public static TaskResponse from(Task task) {
		return new TaskResponse(task.getId(), task.getTitle(), task.isCompleted());
	}

}
