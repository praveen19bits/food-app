package com.roulette.food_app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.roulette.food_app.config.JpaConfig;
import com.roulette.food_app.config.TestcontainersConfiguration;
import com.roulette.food_app.entity.UserEntity;
import com.roulette.food_app.repository.GroupRepository;
import com.roulette.food_app.repository.MembershipRepository;
import com.roulette.food_app.repository.UserRepository;

@DataJpaTest
@Import({TestcontainersConfiguration.class, JpaConfig.class, GroupService.class})
@Sql("/clean-database.sql")
// Without the test's own transaction, so that the service's transaction really ends.
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class GroupCreationTransactionTests {

    @Autowired
    private GroupService groupService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private GroupRepository groupRepository;

    @MockitoBean
    private MembershipRepository membershipRepository;

    @MockitoBean
    private BusinessMetrics metrics;

    @Test
    void noGroupRemainsWhenTheOwnersMembershipCannotBeSaved() {
        userRepository.save(new UserEntity("Sam", "sam@team42.com", "hashed"));
        given(membershipRepository.save(any())).willThrow(new IllegalStateException("membership failed"));

        assertThatThrownBy(() -> groupService.create(new CreateGroupCmd("Team 42", "Asia/Kolkata", "sam@team42.com")))
                .hasMessage("membership failed");

        assertThat(groupRepository.count()).isZero();
    }
}
