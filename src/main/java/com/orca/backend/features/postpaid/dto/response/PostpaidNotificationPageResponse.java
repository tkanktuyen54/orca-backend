package com.orca.backend.features.postpaid.dto.response;

import java.util.List;

import com.orca.backend.features.postpaid.dto.PostpaidNotificationDto;

public record PostpaidNotificationPageResponse(List<PostpaidNotificationDto> items, long unreadCount) {
}
