package com.destore.notification.controller;

import com.destore.dto.ApiResponse;
import com.destore.notification.entity.Notification;
import com.destore.notification.entity.NotificationType;
import com.destore.notification.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    @GetMapping
    public ResponseEntity<ApiResponse<List<Notification>>> list(
            @RequestParam(required = false) NotificationType type,
            @RequestParam(required = false) String recipient) {
        if (type != null) {
            return ResponseEntity.ok(ApiResponse.success(notificationService.byType(type)));
        }
        if (recipient != null && !recipient.isBlank()) {
            return ResponseEntity.ok(ApiResponse.success(notificationService.byRecipient(recipient)));
        }
        return ResponseEntity.ok(ApiResponse.success(notificationService.recent()));
    }
}
