package com.orca.backend.features.postpaid.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.orca.backend.features.postpaid.PostpaidApiContract;
import com.orca.backend.features.postpaid.dto.PostpaidDocumentDto;
import com.orca.backend.features.postpaid.exception.PostpaidError;
import com.orca.backend.features.postpaid.exception.PostpaidException;
import com.orca.backend.features.postpaid.repository.PostpaidDocumentRepository;
import com.orca.backend.features.postpaid.repository.PostpaidDocumentRepository.DocumentRecord;
import com.orca.backend.features.postpaid.repository.PostpaidDocumentRepository.NewDocument;

/**
 * Closing statements (D11, D23, SC-10, K9): temporary uploads, downloads, deletes and the {@code documentIds} rules of a closing.
 * A temporary upload belongs to its uploader only; to any other actor it does not exist.
 */
@Service
public class PostpaidDocumentService {

	private static final Map<String, Set<String>> CONTENT_TYPES = Map.of("pdf", Set.of("application/pdf"), "jpg",
		Set.of("image/jpeg", "image/jpg", "image/pjpeg"), "jpeg", Set.of("image/jpeg", "image/jpg", "image/pjpeg"), "png",
		Set.of("image/png"), "xml", Set.of("application/xml", "text/xml"));
	private static final Map<String, Object> UPLOAD_LIMITS = Map.of("maxFileSizeBytes", PostpaidApiContract.MAX_FILE_SIZE_BYTES,
		"allowedExtensions", PostpaidApiContract.UPLOAD_EXTENSIONS);
	/** Expired uploads stay a further lifetime so attaching them still answers 422 {@code DocumentExpired}, then go. */
	private static final Duration CLEANUP_AFTER = PostpaidApiContract.TEMPORARY_DOCUMENT_LIFETIME.multipliedBy(2);
	private static final int MAX_FILE_NAME_LENGTH = 255;
	private static final String DOCUMENT_IDS = "documentIds";

	private final PostpaidDocumentRepository documents;
	private final PostpaidTime time;

	public PostpaidDocumentService(PostpaidDocumentRepository documents, PostpaidTime time) {
		this.documents = documents;
		this.time = time;
	}

	/** Stores one file as a temporary upload of the actor after checking emptiness, size, extension and declared type. */
	@Transactional
	public PostpaidDocumentDto upload(PostpaidActor actor, MultipartFile file) {
		if (file.isEmpty()) {
			throw PostpaidException.of(PostpaidError.FILE_REQUIRED, UPLOAD_LIMITS);
		}
		if (file.getSize() > PostpaidApiContract.MAX_FILE_SIZE_BYTES) {
			throw PostpaidException.fileTooLarge();
		}
		String name = fileName(file.getOriginalFilename());
		String contentType = contentType(name, file.getContentType());
		byte[] content = bytes(file);
		Instant now = time.now();
		documents.deleteTemporaryUploadedBefore(now.minus(CLEANUP_AFTER));
		long id = documents.insert(new NewDocument(actor.id(), name, contentType, content, now));
		return new DocumentRecord(id, actor.id(), null, name, contentType, content.length, now).toDto();
	}

	/** Attached documents are readable by every viewer; a temporary upload only by its uploader (K9). */
	@Transactional(readOnly = true)
	public Download download(PostpaidActor actor, long id) {
		var document = visible(documents.findMetadata(id).orElse(null), actor);
		byte[] content = documents.readContent(id).orElseThrow(() -> PostpaidException.of(PostpaidError.DOCUMENT_NOT_FOUND));
		return new Download(document.fileName(), MediaType.parseMediaType(document.contentType()), content);
	}

	/** Deletes a temporary upload of the actor; attached documents only leave through a successful closing update. */
	@Transactional
	public DeletedDocument delete(PostpaidActor actor, long id) {
		var document = visible(documents.lockMetadata(id).orElse(null), actor);
		if (!document.temporary()) {
			throw PostpaidException.of(PostpaidError.DOCUMENT_ALREADY_ATTACHED);
		}
		documents.delete(id);
		return new DeletedDocument(id);
	}

	/**
	 * Checks the final {@code documentIds} of a closing in contract order ({@code DocumentNotFound}, {@code DocumentAlreadyAttached},
	 * {@code DocumentExpired}, {@code TooManyDocuments}) and locks the new uploads. {@code current} are the documents attached to
	 * the period being edited, empty when creating. Nothing is written.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public Attachment prepare(PostpaidActor actor, Collection<Long> documentIds, Collection<Long> current, Instant now) {
		var ids = new LinkedHashSet<>(documentIds);
		List<DocumentRecord> added = new ArrayList<>();
		for (long id : ids) {
			if (current.contains(id)) {
				continue;
			}
			var document = documents.lockMetadata(id).orElse(null);
			if (document == null || document.temporary() && document.ownerId() != actor.id()) {
				throw attachError(PostpaidError.DOCUMENT_NOT_FOUND, id);
			}
			added.add(document);
		}
		for (var document : added) {
			if (!document.temporary()) {
				throw attachError(PostpaidError.DOCUMENT_ALREADY_ATTACHED, document.id());
			}
		}
		for (var document : added) {
			if (expired(document, now)) {
				throw attachError(PostpaidError.DOCUMENT_EXPIRED, document.id());
			}
		}
		if (ids.size() > PostpaidApiContract.MAX_DOCUMENTS_PER_PERIOD) {
			throw PostpaidException.of(PostpaidError.TOO_MANY_DOCUMENTS);
		}
		return new Attachment(added.stream().map(DocumentRecord::id).toList(),
			current.stream().filter(id -> !ids.contains(id)).toList());
	}

	/** Deletes the documents dropped from the period and attaches the new uploads, inside the closing's transaction. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void apply(long periodId, Attachment attachment) {
		attachment.removed().forEach(documents::delete);
		for (long id : attachment.added()) {
			if (!documents.attach(id, periodId)) {
				throw PostpaidException.of(PostpaidError.VERSION_CONFLICT);
			}
		}
	}

	/** A temporary upload expires {@link PostpaidApiContract#TEMPORARY_DOCUMENT_LIFETIME} after {@code uploadedAt}, by the BE clock. */
	public static boolean expired(DocumentRecord document, Instant now) {
		return document.temporary() && !document.uploadedAt().plus(PostpaidApiContract.TEMPORARY_DOCUMENT_LIFETIME).isAfter(now);
	}

	private static DocumentRecord visible(DocumentRecord document, PostpaidActor actor) {
		if (document == null || document.temporary() && document.ownerId() != actor.id()) {
			throw PostpaidException.of(PostpaidError.DOCUMENT_NOT_FOUND);
		}
		return document;
	}

	private static PostpaidException attachError(PostpaidError error, long documentId) {
		return PostpaidException.of(error, DOCUMENT_IDS, Map.of("documentId", documentId));
	}

	private static String fileName(String original) {
		String raw = original == null ? "" : original;
		String name = raw.substring(Math.max(raw.lastIndexOf('/'), raw.lastIndexOf('\\')) + 1).replaceAll("\\p{Cntrl}", "").strip();
		if (name.length() > MAX_FILE_NAME_LENGTH) {
			throw PostpaidException.invalid("file", "Tên file không được dài quá 255 ký tự.");
		}
		return name;
	}

	/** The extension must be allowed and the declared content type must match it; returns the declared type without parameters. */
	private static String contentType(String fileName, String declared) {
		int dot = fileName.lastIndexOf('.');
		var allowed = dot < 0 ? null : CONTENT_TYPES.get(fileName.substring(dot + 1).toLowerCase(Locale.ROOT));
		String type = declaredType(declared);
		if (allowed == null || type == null || !allowed.contains(type)) {
			throw PostpaidException.of(PostpaidError.FILE_TYPE_NOT_ALLOWED, UPLOAD_LIMITS);
		}
		return type;
	}

	private static String declaredType(String declared) {
		if (declared == null || declared.isBlank()) {
			return null;
		}
		try {
			// Parameters are dropped before parsing: an unknown charset such as "binary" would make the whole type invalid.
			var type = MediaType.parseMediaType(declared.split(";", 2)[0]);
			return (type.getType() + "/" + type.getSubtype()).toLowerCase(Locale.ROOT);
		} catch (InvalidMediaTypeException error) {
			return null;
		}
	}

	private static byte[] bytes(MultipartFile file) {
		try {
			return file.getBytes();
		} catch (IOException error) {
			throw new UncheckedIOException(error);
		}
	}

	public record Download(String fileName, MediaType contentType, byte[] content) {
	}

	public record DeletedDocument(long id) {
	}

	/** New uploads to attach and attached documents to delete when the closing is saved. */
	public record Attachment(List<Long> added, List<Long> removed) {
	}
}
