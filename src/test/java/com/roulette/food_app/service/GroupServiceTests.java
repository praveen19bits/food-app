package com.roulette.food_app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import com.roulette.food_app.entity.GroupEntity;
import com.roulette.food_app.entity.MembershipEntity;
import com.roulette.food_app.entity.MembershipId;
import com.roulette.food_app.entity.UserEntity;
import com.roulette.food_app.exception.ResourceNotFoundException;
import com.roulette.food_app.repository.GroupRepository;
import com.roulette.food_app.repository.MembershipRepository;
import com.roulette.food_app.repository.RestaurantRepository;
import com.roulette.food_app.repository.UserRepository;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

@ExtendWith(MockitoExtension.class)
class GroupServiceTests {

    @Mock
    private UserRepository userRepository;

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private MembershipRepository membershipRepository;

    @Mock
    private RestaurantRepository restaurantRepository;

    private GroupService groupService;

    @BeforeEach
    void setUp() {
        groupService = new GroupService(
                userRepository,
                groupRepository,
                membershipRepository,
                restaurantRepository,
                new BusinessMetrics(new SimpleMeterRegistry()));
    }

    @Test
    void createRecordsTheUserAsOwnerAndMember() {
        UserEntity sam = new UserEntity("Sam", "sam@team42.com", "hashed");
        ReflectionTestUtils.setField(sam, "id", 7L);
        given(userRepository.findByEmail("sam@team42.com")).willReturn(Optional.of(sam));
        given(groupRepository.save(any())).willAnswer(invocation -> {
            GroupEntity group = invocation.getArgument(0);
            ReflectionTestUtils.setField(group, "id", 42L);
            return group;
        });

        GroupResult result = groupService.create(new CreateGroupCmd(" Team 42 ", "Asia/Kolkata", "sam@team42.com"));

        assertThat(result).isEqualTo(new GroupResult(42L, "Team 42", "Asia/Kolkata", 7L));
        ArgumentCaptor<MembershipEntity> membership = ArgumentCaptor.forClass(MembershipEntity.class);
        verify(membershipRepository).save(membership.capture());
        assertThat(membership.getValue().getId()).isEqualTo(new MembershipId(42L, 7L));
    }

    @Test
    void createIsRejectedWhenTheAccountNoLongerExists() {
        given(userRepository.findByEmail("gone@team42.com")).willReturn(Optional.empty());

        assertThatThrownBy(() ->
                        groupService.create(new CreateGroupCmd("Team 42", "Asia/Kolkata", "gone@team42.com")))
                .isInstanceOf(ResourceNotFoundException.class);

        verifyNoInteractions(groupRepository, membershipRepository);
    }

    @Test
    void restaurantListOfANewGroupIsEmptyForItsMember() {
        given(membershipRepository.existsByIdGroupIdAndUserEmail(42L, "sam@team42.com")).willReturn(true);
        given(restaurantRepository.findByGroupIdAndRemovedAtIsNullOrderById(42L)).willReturn(List.of());

        assertThat(groupService.listRestaurants(42L, "sam@team42.com")).isEmpty();
    }

    @Test
    void restaurantListIsNotReadForANonMember() {
        given(membershipRepository.existsByIdGroupIdAndUserEmail(42L, "ben@team42.com")).willReturn(false);

        assertThatThrownBy(() -> groupService.listRestaurants(42L, "ben@team42.com"))
                .isInstanceOf(ResourceNotFoundException.class);

        verifyNoInteractions(restaurantRepository);
    }
}
