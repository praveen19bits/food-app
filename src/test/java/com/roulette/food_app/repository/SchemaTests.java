package com.roulette.food_app.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;

import com.roulette.food_app.config.JpaConfig;
import com.roulette.food_app.config.TestcontainersConfiguration;

/**
 * The rules that the database itself enforces, as listed in docs/database-design.md. Hibernate
 * only logs an error if it can't create one of them, so without these tests it could go missing.
 */
@DataJpaTest
@Import({TestcontainersConfiguration.class, JpaConfig.class})
@Sql("/clean-database.sql")
class SchemaTests {

    @Autowired
    private JdbcTemplate jdbc;

    private long user;
    private long group;
    private long restaurant;
    private long round;

    @BeforeEach
    void createRound() {
        user = insert("app_user (name, email, password_hash, created_at, updated_at)", "'Sam', 'sam@team42.com', 'x'");
        group = insert("lunch_group (name, owner_id, time_zone, created_at, updated_at)", "'Team 42', " + user + ", 'Asia/Kolkata'");
        restaurant = insert("restaurant (group_id, name, created_at, updated_at)", group + ", 'Udupi'");
        round = insert(
                "lunch_round (group_id, round_date, closes_at, status, created_at, updated_at)",
                group + ", '2026-12-01', now(), 'OPEN'");
        jdbc.update(
                "INSERT INTO round_option (round_id, restaurant_id, restaurant_name, created_at, updated_at)"
                        + " VALUES (?, ?, 'Udupi', now(), now())",
                round, restaurant);
    }

    private long insert(String tableAndColumns, String values) {
        return jdbc.queryForObject(
                "INSERT INTO " + tableAndColumns + " VALUES (" + values + ", now(), now()) RETURNING id", Long.class);
    }

    private void assertRejected(String constraint, String sql, Object... parameters) {
        assertThatThrownBy(() -> jdbc.update(sql, parameters))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            ix_membership_user        | (user_id)
            ix_restaurant_group       | (group_id)
            ix_lunch_round_due        | (closes_at) WHERE ((status)::text = 'OPEN'::text)
            ix_lunch_round_unqueued   | (closed_at) WHERE (((status)::text = 'CLOSED'::text) AND (notifications_queued_at IS NULL))
            ix_vote_round_restaurant  | (round_id, restaurant_id)
            ix_notification_pending   | (next_attempt_at) WHERE ((status)::text = 'PENDING'::text)
            ix_photo_round            | (round_id, created_at DESC)
            ix_photo_retention        | (created_at) WHERE (removed_at IS NULL)
            """)
    void indexExists(String name, String definition) {
        assertThat(jdbc.queryForList("SELECT indexdef FROM pg_indexes WHERE indexname = ?", String.class, name))
                .singleElement()
                .asString()
                .endsWith(definition);
    }

    @Test
    void foreignKeysHaveTheirDesignedNames() {
        assertThat(jdbc.queryForList("SELECT conname FROM pg_constraint WHERE contype = 'f'", String.class))
                .containsExactlyInAnyOrder(
                        "fk_lunch_group_owner", "fk_membership_group", "fk_membership_user", "fk_restaurant_group",
                        "fk_opening_hours_restaurant", "fk_menu_item_restaurant", "fk_lunch_round_group",
                        "fk_lunch_round_winner", "fk_round_option_round", "fk_round_option_restaurant",
                        "fk_vote_option", "fk_vote_user", "fk_notification_round", "fk_notification_user",
                        "fk_photo_round", "fk_photo_user", "fk_payment_user", "fk_payment_round");
    }

    @Test
    void groupHasOneRoundPerDay() {
        assertRejected(
                "uk_lunch_round_group_date",
                "INSERT INTO lunch_round (group_id, round_date, closes_at, status, created_at, updated_at)"
                        + " VALUES (?, '2026-12-01', now(), 'OPEN', now(), now())",
                group);
    }

    @Test
    void openRoundHasNoWinner() {
        assertRejected("ck_lunch_round_closed", "UPDATE lunch_round SET winner_restaurant_id = ? WHERE id = ?", restaurant, round);
    }

    @Test
    void closedRoundHasAClosingMoment() {
        assertRejected("ck_lunch_round_closed", "UPDATE lunch_round SET status = 'CLOSED' WHERE id = ?", round);
    }

    @Test
    void memberHasOneVotePerRound() {
        String vote = "INSERT INTO vote (round_id, user_id, restaurant_id, created_at, updated_at) VALUES (?, ?, ?, now(), now())";
        jdbc.update(vote, round, user, restaurant);
        assertRejected("vote_pkey", vote, round, user, restaurant);
    }

    @Test
    void voteIsForARestaurantOfTheRound() {
        long other = insert("restaurant (group_id, name, created_at, updated_at)", group + ", 'Added later'");
        assertRejected(
                "fk_vote_option",
                "INSERT INTO vote (round_id, user_id, restaurant_id, created_at, updated_at) VALUES (?, ?, ?, now(), now())",
                round, user, other);
    }

    @Test
    void memberHasOneNotificationPerRound() {
        String notification = "INSERT INTO notification (round_id, user_id, status, attempts, next_attempt_at, created_at,"
                + " updated_at) VALUES (?, ?, 'PENDING', 0, now(), now(), now())";
        jdbc.update(notification, round, user);
        assertRejected("notification_pkey", notification, round, user);
    }

    @Test
    void paymentKeyIsUsedOncePerUser() {
        String payment = "INSERT INTO payment (user_id, round_id, idempotency_key, amount, currency, created_at, updated_at)"
                + " VALUES (?, ?, ?, 5, 'INR', now(), now())";
        UUID key = UUID.randomUUID();
        jdbc.update(payment, user, round, key);
        assertRejected("uk_payment_user_key", payment, user, round, key);
    }

    @Test
    void paymentIsPositive() {
        assertRejected(
                "ck_payment_amount",
                "INSERT INTO payment (user_id, round_id, idempotency_key, amount, currency, created_at, updated_at)"
                        + " VALUES (?, ?, gen_random_uuid(), 0, 'INR', now(), now())",
                user, round);
    }

    @ParameterizedTest
    @CsvSource({
        "ck_photo_size, image/jpeg, 10485761, NULL, $$a$$",
        "ck_photo_content_type, image/gif, 100, NULL, $$a$$",
        "ck_photo_removed, image/jpeg, 100, now(), $$a$$",
        "ck_photo_removed, image/jpeg, 100, NULL, NULL"
    })
    void photoIsValid(String constraint, String type, int size, String removedAt, String key) {
        assertRejected(
                constraint,
                "INSERT INTO photo (round_id, user_id, object_key, preview_key, content_type, size_bytes, removed_at,"
                        + " created_at, updated_at) VALUES (?, ?, " + key + ", " + key + ", ?, ?, " + removedAt + ", now(), now())",
                round, user, type, size);
    }

    @Test
    void openingHoursAreOnAKnownDay() {
        assertRejected(
                "ck_opening_hours_day",
                "INSERT INTO opening_hours (restaurant_id, day_of_week, opens_at, closes_at) VALUES (?, 8, '09:00', '10:00')",
                restaurant);
    }

    @Test
    void restaurantMayOpenTwiceADay() {
        String hours = "INSERT INTO opening_hours (restaurant_id, day_of_week, opens_at, closes_at) VALUES (?, 1, ?::time, '23:00')";
        jdbc.update(hours, restaurant, "09:00");
        jdbc.update(hours, restaurant, "18:00");
        assertThat(jdbc.queryForList("SELECT opens_at::text FROM opening_hours", String.class))
                .isEqualTo(List.of("09:00:00", "18:00:00"));
        assertRejected("opening_hours_pkey", hours, restaurant, "18:00");
    }
}
