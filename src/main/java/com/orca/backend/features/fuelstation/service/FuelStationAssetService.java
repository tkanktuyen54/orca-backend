package com.orca.backend.features.fuelstation.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.orca.backend.features.fuelstation.FuelStationApiContract;
import com.orca.backend.features.fuelstation.dto.FuelBaremReadingDto;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.SensorInput;
import com.orca.backend.features.fuelstation.dto.request.FuelBaremPreviewRequest;
import com.orca.backend.features.fuelstation.dto.request.FuelSensorCheckRequest;
import com.orca.backend.features.fuelstation.dto.response.FuelBaremPreviewResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelBaremUploadResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelImageUploadResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelSensorCheckResponse;
import com.orca.backend.features.fuelstation.exception.FuelStationException;
import com.orca.backend.features.fuelstation.repository.FuelDocumentRepository;
import com.orca.backend.features.fuelstation.repository.FuelDocumentRepository.DocumentMetadata;
import com.orca.backend.features.fuelstation.repository.FuelDocumentRepository.NewDocument;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver.Actor;
import com.orca.backend.features.fuelstation.service.FuelStationLookupService.Sensor;

@Service
public class FuelStationAssetService {

	static final long MAXIMUM_UPLOAD_BYTES = 10L * 1024 * 1024;
	static final Duration TEMPORARY_LIFETIME = Duration.ofHours(24);
	private static final String BAREM_FIELD = FuelBaremWorkbookHandler.FIELD;
	private static final String CODE = "InternalFuelStationRequest.";

	private final FuelDocumentRepository documents;
	private final FuelDocumentAccessService access;
	private final FuelSensorCheckService sensorChecks;
	private final Clock clock = Clock.systemUTC();

	FuelStationAssetService(FuelDocumentRepository documents, FuelDocumentAccessService access, FuelSensorCheckService sensorChecks) {
		this.documents = documents;
		this.access = access;
		this.sensorChecks = sensorChecks;
	}

	@Transactional(readOnly = true)
	public FuelSensorCheckResponse check(Actor actor, FuelSensorCheckRequest request) {
		actor.requireView();
		Sensor sensor = FuelSensorReadingResolver.require(request == null ? null : request.vendor(),
			request == null ? null : request.sensorExternalId(), "vendor", "sensorExternalId");
		return sensorChecks.check(sensor.sensorExternalId(), null);
	}

	@Transactional
	public FuelBaremUploadResponse uploadBarem(Actor actor, MultipartFile file, String sensorVendor, String externalSensorKey) {
		actor.requireCreate();
		if (file == null || file.isEmpty()) {
			throw FuelStationException.validation(BAREM_FIELD, CODE + "BaremUploadFileRequired", "A barem file is required.",
				Map.of());
		}
		String name = fileName(file, BAREM_FIELD);
		if (!name.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
			throw FuelStationException.validation(BAREM_FIELD, CODE + "BaremUploadFileTypeUnsupported",
				"Only .xlsx barem files are supported.", Map.of());
		}
		if (file.getSize() > MAXIMUM_UPLOAD_BYTES) {
			throw FuelStationException.validation(BAREM_FIELD, CODE + "BaremUploadFileTooLarge",
				"The barem file exceeds 10 MB.", Map.of("maximumBytes", MAXIMUM_UPLOAD_BYTES));
		}
		Instant now = now();
		FuelBaremReadingDto reading = optionalReading(sensorVendor, externalSensorKey, "sensorVendor", "externalSensorKey", now);
		byte[] bytes = bytes(file);
		FuelBaremCurveModel curve = FuelBaremWorkbookHandler.parse(bytes);
		FuelBaremReadingDto current = reading == null ? null : FuelSensorReadingResolver.withVolume(reading, curve, "externalSensorKey");
		String hash = sha256(bytes);
		Instant expires = now.plus(TEMPORARY_LIFETIME);
		String contentType = FuelStationApiContract.XLSX_CONTENT_TYPE;
		long id = documents.insert(new NewDocument(actor.key(), FuelDocumentRepository.BAREM, name, contentType, bytes, hash,
			access.pointsJson(curve), now, expires));
		return new FuelBaremUploadResponse(FuelBaremCurveModel.METHOD, FuelBaremCurveModel.METHOD_VERSION, curve.points().size(),
			curve.minHeightCm(), curve.maxHeightCm(), curve.minVolumeLiters(), curve.maxVolumeLiters(), curve.points(),
			current, id, name, contentType, bytes.length, now, expires, hash);
	}

	@Transactional(readOnly = true)
	public FuelBaremPreviewResponse preview(Actor actor, FuelBaremPreviewRequest request) {
		actor.requireCreate();
		Instant now = now();
		DocumentMetadata metadata = access.requireOwned(actor, request == null ? null : request.fileAttachmentId(),
			FuelDocumentRepository.BAREM, "fileAttachmentId", now);
		SensorInput sensor = request.sensor();
		FuelBaremReadingDto reading = sensor == null ? null : optionalReading(sensor.vendor(), sensor.externalSensorKey(),
			"sensor.vendor", "sensor.externalSensorKey", now);
		FuelBaremCurveModel curve = access.curve(metadata);
		FuelBaremReadingDto current = reading == null ? null
			: FuelSensorReadingResolver.withVolume(reading, curve, "sensor.externalSensorKey");
		return new FuelBaremPreviewResponse(FuelBaremCurveModel.METHOD, FuelBaremCurveModel.METHOD_VERSION, curve.points().size(),
			curve.minHeightCm(), curve.maxHeightCm(), curve.minVolumeLiters(), curve.maxVolumeLiters(), curve.points(),
			current, metadata.id(), metadata.originalName(), metadata.mediaType(), metadata.contentHash());
	}

	public byte[] template(Actor actor) {
		actor.requireView();
		return FuelBaremWorkbookHandler.template();
	}

	@Transactional
	public FuelImageUploadResponse uploadImage(Actor actor, MultipartFile file) {
		actor.requireCreate();
		if (file == null || file.isEmpty()) {
			throw FuelStationException.validation("file", "Document.FileRequired", "A file is required.", Map.of());
		}
		String name = fileName(file, "file");
		if (file.getSize() > MAXIMUM_UPLOAD_BYTES) {
			throw FuelStationException.validation("file", "Document.FileTooLarge", "The file exceeds 10 MB.",
				Map.of("maximumBytes", MAXIMUM_UPLOAD_BYTES));
		}
		byte[] bytes = bytes(file);
		MediaType type = imageType(bytes);
		Instant now = now();
		long id = documents.insert(new NewDocument(actor.key(), FuelDocumentRepository.IMAGE, name, type.toString(), bytes,
			sha256(bytes), null, now, now.plus(TEMPORARY_LIFETIME)));
		return new FuelImageUploadResponse(id, FuelStationApiContract.documentUrl(id));
	}

	@Transactional(readOnly = true)
	public Download download(Actor actor, long id) {
		DocumentMetadata metadata = access.requireReadable(actor, id, now());
		return new Download(metadata.originalName(), MediaType.parseMediaType(metadata.mediaType()),
			FuelDocumentRepository.IMAGE.equals(metadata.kind()), access.content(id));
	}

	private FuelBaremReadingDto optionalReading(String vendor, String key, String vendorField, String keyField, Instant now) {
		boolean hasVendor = vendor != null && !vendor.isBlank();
		boolean hasKey = key != null && !key.isBlank();
		if (!hasVendor && !hasKey) {
			return null;
		}
		return FuelSensorReadingResolver.requireReading(FuelSensorReadingResolver.require(vendor, key, vendorField, keyField), keyField,
			now);
	}

	private static String fileName(MultipartFile file, String field) {
		String original = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
		String name = original.substring(Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1)
			.replaceAll("\\p{Cntrl}", "").strip();
		if (name.isEmpty() || name.length() > 255 || name.startsWith(".")) {
			throw FuelStationException.validation(field, "Document.InvalidFileName", "The file name is invalid.", Map.of());
		}
		return name;
	}

	private static MediaType imageType(byte[] bytes) {
		if (startsWith(bytes, 0, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
			return MediaType.IMAGE_PNG;
		}
		if (startsWith(bytes, 0, 0xFF, 0xD8, 0xFF)) {
			return MediaType.IMAGE_JPEG;
		}
		if (startsWith(bytes, 0, 'R', 'I', 'F', 'F') && startsWith(bytes, 8, 'W', 'E', 'B', 'P')) {
			return MediaType.parseMediaType("image/webp");
		}
		throw FuelStationException.validation("file", "Document.UnsupportedContentType",
			"Only PNG, JPEG or WebP images are supported.", Map.of());
	}

	private static boolean startsWith(byte[] bytes, int offset, int... signature) {
		if (bytes.length < offset + signature.length) {
			return false;
		}
		for (int index = 0; index < signature.length; index++) {
			if ((bytes[offset + index] & 0xFF) != signature[index]) {
				return false;
			}
		}
		return true;
	}

	private static byte[] bytes(MultipartFile file) {
		try {
			return file.getBytes();
		} catch (IOException error) {
			throw new UncheckedIOException(error);
		}
	}

	static String sha256(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		} catch (NoSuchAlgorithmException error) {
			throw new IllegalStateException(error);
		}
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	public record Download(String fileName, MediaType mediaType, boolean inline, byte[] contents) {
	}
}
