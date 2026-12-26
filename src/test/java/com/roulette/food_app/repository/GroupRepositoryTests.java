package com.roulette.food_app.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;

import com.roulette.food_app.config.JpaConfig;
import com.roulette.food_app.config.TestcontainersConfiguration;
import com.roulette.food_app.entity.GroupEntity;
import com.roulette.food_app.entity.MembershipEntity;
import com.roulette.food_app.entity.MembershipId;
import com.roulette.food_app.entity.RestaurantEntity;
import com.roulette.food_app.entity.UserEntity;

@DataJpaTest
@Import({TestcontainersConfiguration.class, JpaConfig.class})
@Sql("/clean-database.sql")
class GroupRepositoryTests {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private GroupRepository groupRepository;

    @Autowired
    private MembershipRepository membershipRepository;

    @Autowired
    private RestaurantRepository restaurantRepository;

    @Autowired
    private TestEntityManager entityManager;

    // Nothing in the application can add or remove a restaurant yet (UC-009), and the
    // constraint tests need rows that the entities would not produce.
    @Autowired
    private JdbcTemplate jdbc;

    private UserEntity sam;
    private GroupEntity team42;

    @BeforeEach
    void createGroup() {
        sam = userRepository.saveAndFlush(new UserEntity("Sam", "sam@team42.com", "hashed"));
        team42 = groupRepository.saveAndFlush(new GroupEntity("Team 42", "Asia/Kolkata", sam));
    }

    @Test
    void storesTheGroupWithItsOwner() {
        entityManager.clear();

        GroupEntity stored = groupRepository.findById(team42.getId()).orElseThrow();
        assertThat(stored.getName()).isEqualTo("Team 42");
        assertThat(stored.getTimeZone()).isEqualTo("Asia/Kolkata");
        assertThat(stored.getOwner().getId()).isEqualTo(sam.getId());
        assertThat(stored.getCreatedAt()).isNotNull();
    }

    @Test
    void databaseRejectsAGroupWithoutAnOwner() {
        assertThatThrownBy(() -> insertGroup(null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("owner_id");
    }

    @Test
    void databaseRejectsAnOwnerWhoDoesNotExist() {
        assertThatThrownBy(() -> insertGroup(-1L))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_lunch_group_owner");
    }

    @Test
    void findsMembershipByGroupAndEmail() {
        userRepository.saveAndFlush(new UserEntity("Ben", "ben@team42.com", "hashed"));
        GroupEntity other = groupRepository.saveAndFlush(new GroupEntity("Other", "Asia/Tokyo", sam));
        membershipRepository.saveAndFlush(new MembershipEntity(team42, sam));
        entityManager.clear();

        assertThat(membershipRepository.findById(new MembershipId(team42.getId(), sam.getId())))
                .hasValueSatisfying(membership -> assertThat(membership.getCreatedAt()).isNotNull());
        assertThat(membershipRepository.existsByIdGroupIdAndUserEmail(team42.getId(), "sam@team42.com")).isTrue();
        assertThat(membershipRepository.existsByIdGroupIdAndUserEmail(team42.getId(), "ben@team42.com")).isFalse();
        assertThat(membershipRepository.existsByIdGroupIdAndUserEmail(other.getId(), "sam@team42.com")).isFalse();
    }

    @Test
    void databaseRejectsJoiningTheSameGroupTwice() {
        membershipRepository.saveAndFlush(new MembershipEntity(team42, sam));
        entityManager.clear();

        assertThatThrownBy(() -> membershipRepository.saveAndFlush(new MembershipEntity(team42, sam)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("membership_pkey");
    }

    @Test
    void databaseRejectsAMembershipOfAGroupThatDoesNotExist() {
        assertThatThrownBy(() -> jdbc.update(
                        "INSERT INTO membership (group_id, user_id, created_at, updated_at) VALUES (-1, ?, now(), now())",
                        sam.getId()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_membership_group");
    }

    @Test
    void newGroupHasNoRestaurants() {
        assertThat(restaurantRepository.findByGroupIdAndRemovedAtIsNullOrderById(team42.getId())).isEmpty();
    }

    @Test
    void listsOnlyTheGroupsOwnRestaurantsThatWereNotRemoved() {
        GroupEntity other = groupRepository.saveAndFlush(new GroupEntity("Other", "Asia/Tokyo", sam));
        insertRestaurant(team42, "Udupi Krishna Bhavan", "4.5", null);
        insertRestaurant(team42, "Closed Diner", null, "2026-12-01T00:00:00Z");
        insertRestaurant(team42, "Mario's Pizzeria", null, null);
        insertRestaurant(other, "Sushi Bar", null, null);

        assertThat(restaurantRepository.findByGroupIdAndRemovedAtIsNullOrderById(team42.getId()))
                .extracting(RestaurantEntity::getName)
                .containsExactly("Udupi Krishna Bhavan", "Mario's Pizzeria");
    }

    @Test
    void databaseRejectsARatingAboveFive() {
        assertThatThrownBy(() -> insertRestaurant(team42, "Too Good", "5.1", null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_restaurant_rating");
    }

    private void insertGroup(Long ownerId) {
        jdbc.update(
                "INSERT INTO lunch_group (name, owner_id, time_zone, created_at, updated_at)"
                        + " VALUES ('Orphan', ?, 'Asia/Kolkata', now(), now())",
                ownerId);
    }

    private void insertRestaurant(GroupEntity group, String name, String rating, String removedAt) {
        jdbc.update(
                "INSERT INTO restaurant (group_id, name, rating, removed_at, created_at, updated_at)"
                        + " VALUES (?, ?, CAST(? AS numeric), CAST(? AS timestamptz), now(), now())",
                group.getId(),
                name,
                rating,
                removedAt);
    }
}
