package com.orca.backend.features.fuelstation.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.orca.backend.features.fuelstation.dto.FuelBaremPointDto;
import com.orca.backend.features.fuelstation.exception.FuelStationException;
import com.orca.backend.features.fuelstation.repository.FuelDocumentRepository;
import com.orca.backend.features.fuelstation.repository.FuelDocumentRepository.DocumentMetadata;
import com.orca.backend.features.fuelstation.repository.FuelDocumentRepository.DocumentUsage;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver.Actor;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Component
class FuelDocumentAccessService {

	private static final TypeReference<List<FuelBaremPointDto>> POINTS = new TypeReference<>() {
	};

	private final FuelDocumentRepository documents;
	private final JsonMapper json;

	FuelDocumentAccessService(FuelDocumentRepository documents, JsonMapper json) {
		this.documents = documents;
		this.json = json;
	}

	/** Loads an upload the actor owns so it can be attached to a proposal or previewed. */
	DocumentMetadata requireOwned(Actor actor, Long id, String kind, String field, Instant now) {
		if (id == null || id < 1) {
			throw FuelStationException.validation(field, "Document.FileDocumentIdInvalid", "The file document ID is invalid.",
				Map.of());
		}
		DocumentMetadata metadata = documents.findMetadata(id).filter(document -> document.kind().equals(kind))
			.orElseThrow(FuelDocumentAccessService::notFound);
		if (!actor.owns(metadata.ownerId())) {
			throw accessDenied();
		}
		requireNotExpired(metadata, documents.findUsage(id), now);
		return metadata;
	}

	/** Loads a document the actor may download: their own upload or one tied to a visible record. */
	DocumentMetadata requireReadable(Actor actor, long id, Instant now) {
		actor.requireView();
		DocumentMetadata metadata = documents.findMetadata(id).orElseThrow(FuelDocumentAccessService::notFound);
		DocumentUsage usage = documents.findUsage(id);
		boolean visible = actor.owns(metadata.ownerId()) || usage.official()
			|| usage.requests().stream().anyMatch(reference -> visible(actor, reference.ownerId(), reference.status()));
		if (!visible) {
			throw accessDenied();
		}
		requireNotExpired(metadata, usage, now);
		return metadata;
	}

	/** Loads a barem that a draft rule already accepted for the request. */
	DocumentMetadata barem(long id) {
		return documents.findMetadata(id).filter(document -> FuelDocumentRepository.BAREM.equals(document.kind()))
			.orElseThrow(FuelDocumentAccessService::notFound);
	}

	byte[] content(long id) {
		return documents.readContent(id).orElseThrow(FuelDocumentAccessService::notFound);
	}

	FuelBaremCurveModel curve(DocumentMetadata metadata) {
		if (metadata.pointsJson() == null) {
			throw notFound();
		}
		return curve(metadata.pointsJson());
	}

	FuelBaremCurveModel curve(String pointsJson) {
		return new FuelBaremCurveModel(json.readValue(pointsJson, POINTS));
	}

	String pointsJson(FuelBaremCurveModel curve) {
		return json.writeValueAsString(curve.points());
	}

	private static void requireNotExpired(DocumentMetadata metadata, DocumentUsage usage, Instant now) {
		if (!usage.referenced() && !metadata.expiresAt().isAfter(now)) {
			throw new FuelStationException(HttpStatus.UNPROCESSABLE_CONTENT, "Document.TemporaryFileExpired", "Problem",
				"The temporary file has expired. Upload it again.", Map.of());
		}
	}

	private static boolean visible(Actor actor, String ownerId, String status) {
		try {
			FuelRequestPolicy.requireVisible(actor, ownerId, status);
			return true;
		} catch (FuelStationException hidden) {
			return false;
		}
	}

	static FuelStationException notFound() {
		return FuelStationException.notFound("Document.NotFound", "The document was not found.");
	}

	private static FuelStationException accessDenied() {
		return new FuelStationException(HttpStatus.FORBIDDEN, "Document.AccessDenied", "Forbidden",
			"You do not have access to this document.", Map.of());
	}
}
