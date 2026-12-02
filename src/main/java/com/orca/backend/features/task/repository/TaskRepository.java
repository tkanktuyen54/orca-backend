package com.orca.backend.features.task.repository;

import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.orca.backend.features.task.entity.Task;

public interface TaskRepository extends JpaRepository<Task, Long> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Task> findTaskById(long id);

}
