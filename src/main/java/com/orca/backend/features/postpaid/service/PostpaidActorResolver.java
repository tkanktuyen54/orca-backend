package com.orca.backend.features.postpaid.service;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Component;

import com.orca.backend.features.postpaid.PostpaidApiContract;
import com.orca.backend.features.postpaid.dto.PostpaidActorRefDto;
import com.orca.backend.features.postpaid.exception.PostpaidError;
import com.orca.backend.features.postpaid.exception.PostpaidException;

@Component
public class PostpaidActorResolver {

	public static final String BRANCH_CODE = PostpaidApiContract.BRANCH_CODE;
	public static final PostpaidActor ADMIN = new PostpaidActor(1, "admin", "Quản trị viên", true, true, true);
	public static final PostpaidActor CLOSER = new PostpaidActor(2, "closer", "Người chốt công nợ", true, true, false);
	public static final PostpaidActor PAYER = new PostpaidActor(3, "payer", "Người ghi nhận thanh toán", true, false, true);
	public static final PostpaidActor VIEWER = new PostpaidActor(4, "viewer", "Người xem", true, false, false);
	private static final List<PostpaidActor> ACTORS = List.of(ADMIN, CLOSER, PAYER, VIEWER);

	private final boolean localEnabled;

	public PostpaidActorResolver(PostpaidProperties properties) {
		this.localEnabled = properties.localEnabled();
	}

	/** Actor of the {@code X-Postpaid-Actor} header: missing or blank is {@code admin}, an unknown value is 403. */
	public PostpaidActor resolve(String header) {
		if (!localEnabled) {
			throw PostpaidException.of(PostpaidError.MODULE_DISABLED);
		}
		if (header == null || header.isBlank()) {
			return ADMIN;
		}
		return findActor(header.strip()).orElseThrow(PostpaidException::forbidden);
	}

	public static Optional<PostpaidActor> findActor(String username) {
		return ACTORS.stream().filter(actor -> actor.username().equals(username)).findFirst();
	}

	public static Optional<PostpaidActor> findActor(long id) {
		return ACTORS.stream().filter(actor -> actor.id() == id).findFirst();
	}

	/** Reference of an actor id stored in a {@code *_by} or {@code actor_id} column. */
	public static PostpaidActorRefDto ref(long id) {
		return findActor(id).map(PostpaidActor::ref)
			.orElseThrow(() -> new IllegalStateException("Unknown postpaid actor id " + id));
	}

	public static PostpaidActorRefDto refOrNull(Long id) {
		return id == null ? null : ref(id);
	}

	public static List<PostpaidActor> all() {
		return ACTORS;
	}
}
