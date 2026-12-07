package com.orca.backend.features.postpaid.dto.response;

public record PostpaidSuccessResponse<T>(boolean isSuccess, T data) {
}
