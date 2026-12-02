package com.orca.backend.features.fuelstation.controller;

import static com.orca.backend.features.fuelstation.FuelStationApiContract.ACTOR_HEADER;
import static com.orca.backend.features.fuelstation.FuelStationApiContract.STATIONS;
import static com.orca.backend.features.fuelstation.controller.FuelStationResponseFactory.success;
import static com.orca.backend.features.fuelstation.controller.FuelStationResponseFactory.workbook;

import java.nio.charset.StandardCharsets;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

import com.orca.backend.features.fuelstation.dto.request.FuelBaremPreviewRequest;
import com.orca.backend.features.fuelstation.dto.request.FuelSensorCheckRequest;
import com.orca.backend.features.fuelstation.dto.response.FuelBaremPreviewResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelBaremUploadResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelImageUploadResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelSensorCheckResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationSuccessResponse;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver;
import com.orca.backend.features.fuelstation.service.FuelStationAssetService;

@FuelStationEndpoint
@RequestMapping(STATIONS)
class FuelStationAssetController {

	private final FuelStationActorResolver identity;
	private final FuelStationAssetService assets;

	FuelStationAssetController(FuelStationActorResolver identity, FuelStationAssetService assets) {
		this.identity = identity;
		this.assets = assets;
	}

	@PostMapping("/sensors/igas/check")
	FuelStationSuccessResponse<FuelSensorCheckResponse> check(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@RequestBody(required = false) FuelSensorCheckRequest request) {
		return success(assets.check(identity.resolve(actor), request));
	}

	@PostMapping(path = "/barem/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	FuelStationSuccessResponse<FuelBaremUploadResponse> uploadBarem(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@RequestParam(name = "file", required = false) MultipartFile file,
		@RequestParam(required = false) String sensorVendor, @RequestParam(required = false) String externalSensorKey) {
		return success(assets.uploadBarem(identity.resolve(actor), file, sensorVendor, externalSensorKey));
	}

	@PostMapping("/barem/preview")
	FuelStationSuccessResponse<FuelBaremPreviewResponse> preview(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@RequestBody(required = false) FuelBaremPreviewRequest request) {
		return success(assets.preview(identity.resolve(actor), request));
	}

	@GetMapping("/barem/template")
	ResponseEntity<byte[]> template(@RequestHeader(name = ACTOR_HEADER, required = false) String actor) {
		return workbook("Barem-cot-dau.xlsx", assets.template(identity.resolve(actor)));
	}

	@PostMapping(path = "/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	FuelStationSuccessResponse<FuelImageUploadResponse> uploadImage(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@RequestParam(name = "file", required = false) MultipartFile file) {
		return success(assets.uploadImage(identity.resolve(actor), file));
	}

	@GetMapping("/documents/{id}")
	ResponseEntity<byte[]> document(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@PathVariable long id) {
		var download = assets.download(identity.resolve(actor), id);
		var disposition = (download.inline() ? ContentDisposition.inline() : ContentDisposition.attachment())
			.filename(download.fileName(), StandardCharsets.UTF_8).build();
		return ResponseEntity.ok().contentType(download.mediaType())
			.header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
			.header("X-Content-Type-Options", "nosniff")
			.cacheControl(CacheControl.noStore().cachePrivate())
			.body(download.contents());
	}
}
