package com.roulette.food_app.controller;

import java.util.List;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.roulette.food_app.service.NotificationResult;
import com.roulette.food_app.service.NotificationService;

/** HTTP API for a member's own notifications (UC-030). */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    /** Lists the results the logged-in user was notified of in the last week, newest first. */
    @GetMapping
    public List<NotificationResult> inbox(Authentication authentication) {
        return notificationService.inbox(authentication.getName());
    }
}
