package com.orca.backend.features.postpaid.dto;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record PostpaidActivityMetadataDto(LocalDate startDate, LocalDate endDate, Integer paymentNo, Long amount) {
}
