package com.orca.backend.features.postpaid.controller;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.multipart.MultipartFile;

import com.orca.backend.features.postpaid.PostpaidApiContract;
import com.orca.backend.features.postpaid.dto.PostpaidDocumentDto;
import com.orca.backend.features.postpaid.dto.response.PostpaidSuccessResponse;
import com.orca.backend.features.postpaid.service.PostpaidActorResolver;
import com.orca.backend.features.postpaid.service.PostpaidDocumentService;
import com.orca.backend.features.postpaid.service.PostpaidDocumentService.DeletedDocument;

/** Closing statements (D11, D23, SC-10): upload and delete need {@code postpaid.close}, download {@code postpaid.view}. */
@PostpaidEndpoint
public class PostpaidDocumentController {

	private final PostpaidActorResolver actors;
	private final PostpaidDocumentService documents;

	public PostpaidDocumentController(PostpaidActorResolver actors, PostpaidDocumentService documents) {
		this.actors = actors;
		this.documents = documents;
	}

	@PostMapping(path = PostpaidApiContract.DOCUMENTS, consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	PostpaidSuccessResponse<PostpaidDocumentDto> upload(
		@RequestHeader(name = PostpaidApiContract.ACTOR_HEADER, required = false) String actorHeader,
		@RequestPart("file") MultipartFile file) {
		return PostpaidResponseFactory.success(documents.upload(actors.resolve(actorHeader).requireClose(), file));
	}

	@DeleteMapping(PostpaidApiContract.DOCUMENT)
	PostpaidSuccessResponse<DeletedDocument> delete(
		@RequestHeader(name = PostpaidApiContract.ACTOR_HEADER, required = false) String actorHeader, @PathVariable long documentId) {
		return PostpaidResponseFactory.success(documents.delete(actors.resolve(actorHeader).requireClose(), documentId));
	}

	@GetMapping(PostpaidApiContract.DOCUMENT_CONTENT)
	ResponseEntity<byte[]> content(@RequestHeader(name = PostpaidApiContract.ACTOR_HEADER, required = false) String actorHeader,
		@PathVariable long documentId) {
		var download = documents.download(actors.resolve(actorHeader).requireView(), documentId);
		return PostpaidResponseFactory.file(download.fileName(), download.contentType(), download.content());
	}
}
