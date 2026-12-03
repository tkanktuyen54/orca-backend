package com.orca.backend.features.fuelstation.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.orca.backend.features.fuelstation.FuelStationApiContract;
import com.orca.backend.features.fuelstation.dto.request.FuelStationListFilterRequest;
import com.orca.backend.features.fuelstation.dto.response.FuelStationListItemResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationPageResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationRequestListItemResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationRequestPageResponse;
import com.orca.backend.features.fuelstation.exception.FuelStationException;
import com.orca.backend.features.fuelstation.repository.FuelStationListRepository;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver.Actor;

@Service
@Transactional(readOnly = true)
public class FuelStationListService {

	private static final int EXPORT_LIMIT = 5000;
	private final FuelStationListRepository reader;

	FuelStationListService(FuelStationListRepository reader) {
		this.reader = reader;
	}

	public FuelStationPageResponse<FuelStationListItemResponse> stations(Actor actor, FuelStationListFilterRequest filters) {
		actor.requireView();
		Pagination page = Pagination.from(filters);
		long total = reader.countStations(filters);
		return new FuelStationPageResponse<>(stationRows(filters, page.size(), page.offset()), total, page.number(), page.size());
	}

	public FuelStationRequestPageResponse<FuelStationRequestListItemResponse> requests(Actor actor, FuelStationListFilterRequest filters) {
		actor.requireRequests();
		Pagination page = Pagination.from(filters);
		long total = reader.countRequests(actor, filters);
		var items = requestRows(actor, filters, page.size(), page.offset());
		return new FuelStationRequestPageResponse<>(items, total, page.number(), page.size(), reader.countPendingRequests(actor));
	}

	public byte[] exportStations(Actor actor, FuelStationListFilterRequest filters) {
		actor.requireView();
		return FuelListWorkbookExporter.stations(stationRows(filters, EXPORT_LIMIT, 0));
	}

	public byte[] exportRequests(Actor actor, FuelStationListFilterRequest filters) {
		actor.requireRequests();
		return FuelListWorkbookExporter.requests(requestRows(actor, filters, EXPORT_LIMIT, 0));
	}

	private List<FuelStationListItemResponse> stationRows(FuelStationListFilterRequest filters, int limit, long offset) {
		return reader.findStations(filters, limit, offset).stream().map(row -> {
			var representative = FuelStationLookupService.representative(row.representativeId()).orElse(null);
			return new FuelStationListItemResponse(row.id(), row.code(), row.name(), row.status(), row.address(), row.representativeId(),
				representative == null ? null : representative.fullName(),
				representative == null ? null : representative.employeeCode(), FuelStationApiContract.documentUrl(row.imageFileId()),
				row.currentFuelLiters(), row.totalCapacityLiters(), row.minimumPumpThresholdLiters(), row.poTriggerLiters(),
				row.createdAtUtc());
		}).toList();
	}

	private List<FuelStationRequestListItemResponse> requestRows(Actor actor, FuelStationListFilterRequest filters, int limit,
		long offset) {
		return reader.findRequests(actor, filters, limit, offset).stream().map(row -> {
			Actor owner = FuelStationActorResolver.findActor(row.ownerId())
				.orElseThrow(() -> new IllegalStateException("Unknown fuel request owner"));
			return new FuelStationRequestListItemResponse(row.id(), row.id(), FuelRequestPolicy.requestCode(row.id()), row.name(),
				row.status(),
				row.status(), row.version(), owner.id(), owner.name(), owner.key(), row.createdAtUtc(), row.updatedAtUtc(),
				FuelRequestPolicy.availableActions(actor, row.ownerId(), row.status()), FuelStationApiContract.requestDetailUrl(row.id()));
		}).toList();
	}

	private record Pagination(int number, int size) {
		private static Pagination from(FuelStationListFilterRequest filters) {
			int number = filters == null || filters.page() == null ? 1 : filters.page();
			int size = filters == null || filters.pageSize() == null ? 20 : Math.min(filters.pageSize(), 100);
			if (number < 1) {
				throw FuelStationException.invalidParameter("page", "The page must be positive.");
			}
			if (size < 1) {
				throw FuelStationException.invalidParameter("pageSize", "The page size must be positive.");
			}
			return new Pagination(number, size);
		}

		private long offset() {
			return (number - 1L) * size;
		}
	}
}
