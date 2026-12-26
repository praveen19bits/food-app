package com.roulette.food_app.controller;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.roulette.food_app.service.GroupDetails;
import com.roulette.food_app.service.InvitationService;

/** HTTP API for people who were invited to a group (UC-005). */
@RestController
@RequestMapping("/api/invites")
public class InvitationController {

    private final InvitationService invitationService;

    public InvitationController(InvitationService invitationService) {
        this.invitationService = invitationService;
    }

    /**
     * Makes the logged-in user a member of the group with this invite code.
     *
     * <p>{@code POST /api/invites/{code}/join}. Responds {@code 200} with the group, also if
     * the user is already a member, {@code 401} without a login and {@code 404} for an
     * invalid code.
     */
    @PostMapping("/{code}/join")
    public GroupDetails join(@PathVariable String code, Authentication authentication) {
        return invitationService.join(code, authentication.getName());
    }
}
