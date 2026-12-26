package com.roulette.food_app.controller;

import java.util.List;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.roulette.food_app.dto.CreateGroupRequest;
import com.roulette.food_app.dto.GroupResponse;
import com.roulette.food_app.dto.InviteResponse;
import com.roulette.food_app.dto.RestaurantResponse;
import com.roulette.food_app.service.CreateGroupCmd;
import com.roulette.food_app.service.GroupDetails;
import com.roulette.food_app.service.GroupResult;
import com.roulette.food_app.service.GroupService;
import com.roulette.food_app.service.GroupSummary;
import com.roulette.food_app.service.InvitationService;
import com.roulette.food_app.service.MyGroupsService;

/** HTTP API for groups. Every endpoint requires a login, which {@code SecurityConfig} enforces. */
@RestController
@RequestMapping("/api/groups")
public class GroupController {

    private final GroupService groupService;

    private final MyGroupsService myGroupsService;
    private final InvitationService invitationService;

    public GroupController(
            GroupService groupService, MyGroupsService myGroupsService, InvitationService invitationService) {
        this.groupService = groupService;
        this.myGroupsService = myGroupsService;
        this.invitationService = invitationService;
    }

    /**
     * Lists the groups the logged-in user belongs to, each with its open round (UC-006, UC-008).
     *
     * <p>{@code GET /api/groups}. Responds {@code 200} with a list that may be empty, and
     * {@code 401} without a login.
     */
    @GetMapping
    public List<GroupSummary> list(Authentication authentication) {
        return myGroupsService.list(authentication.getName());
    }

    /**
     * Shows one group to its members.
     *
     * <p>{@code GET /api/groups/{groupId}}. Responds {@code 200}, {@code 401} without a login,
     * and the same {@code 404} whether the group does not exist or the user is not a member.
     */
    @GetMapping("/{groupId}")
    public GroupDetails get(@PathVariable long groupId, Authentication authentication) {
        return myGroupsService.get(groupId, authentication.getName());
    }

    /**
     * Returns the group's invite code, creating it if needed (UC-005).
     *
     * <p>{@code POST /api/groups/{groupId}/invite}, for the owner. With {@code ?replace=true}
     * the old code stops working and a new one is returned. Responds {@code 200},
     * {@code 403} for other members and {@code 404} for everyone else.
     */
    @PostMapping("/{groupId}/invite")
    public InviteResponse invite(
            @PathVariable long groupId,
            @RequestParam(defaultValue = "false") boolean replace,
            Authentication authentication) {
        return new InviteResponse(invitationService.invite(groupId, authentication.getName(), replace));
    }

    /**
     * Creates a group owned by the logged-in user (UC-004).
     *
     * <p>{@code POST /api/groups}. Responds {@code 201} with the group, {@code 400} for an
     * invalid name or time zone, {@code 401} without a login and {@code 403} without a CSRF
     * token.
     */
    @PostMapping
    public ResponseEntity<GroupResponse> create(
            @Valid @RequestBody CreateGroupRequest request, Authentication authentication) {
        GroupResult result = groupService.create(
                new CreateGroupCmd(request.name(), request.timeZone(), authentication.getName()));
        return ResponseEntity.status(HttpStatus.CREATED).body(GroupResponse.from(result));
    }

    /**
     * Lists a group's restaurants (UC-004).
     *
     * <p>{@code GET /api/groups/{groupId}/restaurants}, for members of the group. Responds
     * {@code 200} with a list that may be empty, {@code 401} without a login, and the same
     * {@code 404} whether the group does not exist or the user is not a member.
     */
    @GetMapping("/{groupId}/restaurants")
    public List<RestaurantResponse> restaurants(@PathVariable Long groupId, Authentication authentication) {
        return groupService.listRestaurants(groupId, authentication.getName()).stream()
                .map(RestaurantResponse::from)
                .toList();
    }
}
