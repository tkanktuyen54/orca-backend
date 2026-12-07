package com.orca.backend.features.postpaid.dto.response;

import java.util.List;

import com.orca.backend.features.postpaid.dto.PostpaidMonthSummaryDto;
import com.orca.backend.features.postpaid.dto.PostpaidPeriodDetailDto;
import com.orca.backend.features.postpaid.dto.PostpaidPeriodSummaryDto;

public record PostpaidMutationResponse(PostpaidPeriodDetailDto period, PostpaidPeriodSummaryDto openPeriod,
	List<PostpaidMonthSummaryDto> affectedMonths, String message) {
}
