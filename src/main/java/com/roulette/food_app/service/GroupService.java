package com.roulette.food_app.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.roulette.food_app.entity.GroupEntity;
import com.roulette.food_app.entity.MembershipEntity;
import com.roulette.food_app.entity.UserEntity;
import com.roulette.food_app.exception.ResourceNotFoundException;
import com.roulette.food_app.repository.GroupRepository;
import com.roulette.food_app.repository.MembershipRepository;
import com.roulette.food_app.repository.RestaurantRepository;
import com.roulette.food_app.repository.UserRepository;

/**
 * Creates groups and reads what belongs to them (UC-004).
 *
 * <p>Users are identified by the email in their session, never by an ID from the request.
 */
@Service
public class GroupService {

    private final UserRepository userRepository;
    private final GroupRepository groupRepository;
    private final MembershipRepository membershipRepository;
    private final RestaurantRepository restaurantRepository;
    private final BusinessMetrics metrics;

    public GroupService(
            UserRepository userRepository,
            GroupRepository groupRepository,
            MembershipRepository membershipRepository,
            RestaurantRepository restaurantRepository,
            BusinessMetrics metrics) {
        this.userRepository = userRepository;
        this.groupRepository = groupRepository;
        this.membershipRepository = membershipRepository;
        this.restaurantRepository = restaurantRepository;
        this.metrics = metrics;
    }

    /**
     * Creates a group and makes the user its owner and first member (FR-GRP-01).
     *
     * <p>Both are saved in one transaction, so a group never exists without its owner as a
     * member. Spaces around the name are removed. Names are not unique.
     *
     * @throws ResourceNotFoundException if the user's account no longer exists
     */
    @Transactional
    public GroupResult create(CreateGroupCmd cmd) {
        UserEntity owner = userRepository
                .findByEmail(AuthService.normalizeEmail(cmd.ownerEmail()))
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        GroupEntity group = groupRepository.save(new GroupEntity(cmd.name().trim(), cmd.timeZone(), owner));
        membershipRepository.save(new MembershipEntity(group, owner));
        metrics.groupCreated();
        return new GroupResult(group.getId(), group.getName(), group.getTimeZone(), owner.getId());
    }

    /**
     * Returns the restaurants on a group's list, in the order they were added. A new group's
     * list is empty.
     *
     * @throws ResourceNotFoundException if the group does not exist or the user is not a member
     */
    @Transactional(readOnly = true)
    public List<RestaurantResult> listRestaurants(Long groupId, String userEmail) {
        // One answer for both cases: a "forbidden" would tell an outsider that the group exists.
        if (!membershipRepository.existsByIdGroupIdAndUserEmail(groupId, AuthService.normalizeEmail(userEmail))) {
            throw new ResourceNotFoundException("Group not found");
        }
        return restaurantRepository.findByGroupIdAndRemovedAtIsNullOrderById(groupId).stream()
                .map(restaurant -> new RestaurantResult(restaurant.getId(), restaurant.getName()))
                .toList();
    }
}
