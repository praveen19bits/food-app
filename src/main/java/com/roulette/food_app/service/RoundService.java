package com.roulette.food_app.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.roulette.food_app.entity.RoundEntity;
import com.roulette.food_app.entity.RoundOptionEntity;
import com.roulette.food_app.entity.RoundStatus;
import com.roulette.food_app.exception.ConflictException;
import com.roulette.food_app.exception.InvalidRequestException;
import com.roulette.food_app.exception.NotAllowedException;
import com.roulette.food_app.exception.ResourceNotFoundException;
import com.roulette.food_app.repository.GroupRepository;
import com.roulette.food_app.repository.RestaurantRepository;
import com.roulette.food_app.repository.RoundOptionRepository;
import com.roulette.food_app.repository.RoundRepository;

/** Opens, shows and closes a group's daily rounds (UC-012 to UC-018, UC-025 to UC-029). */
@Service
public class RoundService {

    /** BR-03. */
    static final LocalTime DEFAULT_CLOSING_TIME = LocalTime.of(12, 15);

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final int HISTORY_PAGE_SIZE = 20;

    private final GroupAccess access;
    private final GroupRepository groupRepository;
    private final RestaurantRepository restaurantRepository;
    private final RoundRepository roundRepository;
    private final RoundOptionRepository optionRepository;
    private final RoundCloser closer;
    private final RoundSnapshots snapshots;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final BusinessMetrics metrics;

    public RoundService(
            GroupAccess access,
            GroupRepository groupRepository,
            RestaurantRepository restaurantRepository,
            RoundRepository roundRepository,
            RoundOptionRepository optionRepository,
            RoundCloser closer,
            RoundSnapshots snapshots,
            JdbcClient jdbc,
            Clock clock,
            BusinessMetrics metrics) {
        this.access = access;
        this.groupRepository = groupRepository;
        this.restaurantRepository = restaurantRepository;
        this.roundRepository = roundRepository;
        this.optionRepository = optionRepository;
        this.closer = closer;
        this.snapshots = snapshots;
        this.jdbc = jdbc;
        this.clock = clock;
        this.metrics = metrics;
    }

    /**
     * Opens today's round with the restaurants now on the group's list (UC-012).
     *
     * @param closingTime time of day in the group's time zone; {@code null} for 12:15 (BR-03)
     * @param title {@code null} for none
     * @return the new round's ID
     * @throws ResourceNotFoundException if the group does not exist or the user is not a member
     * @throws NotAllowedException if the user is not the owner (BR-01)
     * @throws ConflictException if the group already had a round today (BR-02), including one
     *         opened by a simultaneous request, or has no restaurants
     * @throws InvalidRequestException if the closing time has already passed
     */
    @Transactional
    public long open(long groupId, String userEmail, LocalTime closingTime, String title) {
        GroupMember owner = access.requireOwner(groupId, userEmail);
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, owner.timeZone());
        if (roundRepository.findByGroupIdAndDate(groupId, today).isPresent()) {
            throw alreadyOpened();
        }
        var restaurants = restaurantRepository.findByGroupIdAndRemovedAtIsNullOrderById(groupId);
        if (restaurants.isEmpty()) {
            throw new ConflictException("Add a restaurant before starting a round");
        }
        LocalTime time = closingTime == null ? DEFAULT_CLOSING_TIME : closingTime;
        Instant closesAt = today.atTime(time).atZone(owner.timeZone()).toInstant();
        if (!closesAt.isAfter(now)) {
            throw new InvalidRequestException("Closing time " + TIME.format(time) + " has already passed today");
        }

        RoundEntity round;
        try {
            // Flushed now, so that losing against a simultaneous request surfaces here.
            round = roundRepository.saveAndFlush(
                    new RoundEntity(groupRepository.getReferenceById(groupId), today, title, closesAt));
        } catch (DataIntegrityViolationException e) {
            throw alreadyOpened();
        }
        optionRepository.saveAll(restaurants.stream()
                .map(restaurant -> new RoundOptionEntity(round, restaurant))
                .toList());
        metrics.roundOpened();
        return round.getId();
    }

    /**
     * Returns the round with live counts, and closes it first if its time has passed.
     *
     * <p>The counts are up to a second old. The member's own vote is always current (BR-16).
     *
     * @throws ResourceNotFoundException if the round does not exist or the user is not in its group
     */
    public RoundResult get(long roundId, String userEmail) {
        GroupMember member = access.requireRoundMember(roundId, userEmail);
        RoundSnapshot round = snapshots.get(roundId);
        if (round.isOpen() && !round.closesAt().isAfter(clock.instant())) {
            closer.closeIfDue(roundId);
            round = snapshots.refresh(roundId);
        }
        return toResult(member, round);
    }

    /**
     * Closes the round before its time and returns the result (UC-014). Returns the existing
     * result if the round is already closed. Members are notified afterwards (UC-016).
     *
     * @throws ResourceNotFoundException if the round does not exist or the user is not in its group
     * @throws NotAllowedException if the user is not the owner
     */
    public RoundResult close(long roundId, String userEmail) {
        GroupMember owner = access.requireRoundOwner(roundId, userEmail);
        closer.close(roundId);
        return toResult(owner, snapshots.refresh(roundId));
    }

    /**
     * Returns closed rounds, newest first (UC-017).
     *
     * @param before only rounds before this date; {@code null} for the newest
     * @throws ResourceNotFoundException if the group does not exist or the user is not a member
     */
    public RoundHistory history(long groupId, String userEmail, LocalDate before) {
        access.requireMember(groupId, userEmail);
        // One more than a page, to know whether there is another one.
        List<RoundHistory.PastRound> rounds = jdbc.sql("""
                        SELECT r.id, r.round_date, r.title, r.closed_at, o.restaurant_name
                        FROM lunch_round r
                        LEFT JOIN round_option o ON o.round_id = r.id AND o.restaurant_id = r.winner_restaurant_id
                        WHERE r.group_id = ? AND r.status = 'CLOSED' AND r.round_date < ?
                        ORDER BY r.round_date DESC LIMIT ?
                        """)
                .params(groupId, before == null ? LocalDate.of(9999, 1, 1) : before, HISTORY_PAGE_SIZE + 1)
                .query((row, rowNumber) -> new RoundHistory.PastRound(
                        row.getLong("id"),
                        row.getObject("round_date", LocalDate.class),
                        row.getString("title"),
                        row.getObject("closed_at", OffsetDateTime.class).toInstant(),
                        row.getString("restaurant_name")))
                .list();
        if (rounds.size() <= HISTORY_PAGE_SIZE) {
            return new RoundHistory(rounds, null);
        }
        List<RoundHistory.PastRound> page = rounds.subList(0, HISTORY_PAGE_SIZE);
        return new RoundHistory(page, page.getLast().date());
    }

    private RoundResult toResult(GroupMember member, RoundSnapshot round) {
        Long myVote = jdbc.sql("SELECT restaurant_id FROM vote WHERE round_id = ? AND user_id = ?")
                .params(round.id(), member.userId())
                .query(Long.class)
                .optional()
                .orElse(null);
        return new RoundResult(
                round.id(),
                member.groupId(),
                member.groupName(),
                member.owner(),
                member.timeZone().getId(),
                round.title(),
                round.date(),
                round.isOpen() ? RoundStatus.OPEN : RoundStatus.CLOSED,
                round.closesAt(),
                round.closedAt(),
                round.options(),
                myVote,
                round.winner(),
                round.tied());
    }

    private static ConflictException alreadyOpened() {
        return new ConflictException("This group already had its round today");
    }
}
