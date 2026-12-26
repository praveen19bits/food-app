package com.roulette.food_app.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.roulette.food_app.exception.ResourceNotFoundException;
import com.roulette.food_app.repository.RoundRepository;

/** Shows users their groups (UC-006, UC-008). */
@Service
public class MyGroupsService {

    private final JdbcClient jdbc;
    private final GroupAccess access;
    private final RoundRepository roundRepository;
    private final Clock clock;

    public MyGroupsService(JdbcClient jdbc, GroupAccess access, RoundRepository roundRepository, Clock clock) {
        this.jdbc = jdbc;
        this.access = access;
        this.roundRepository = roundRepository;
        this.clock = clock;
    }

    /** Returns every group the user owns or has joined, by name, with its round if one is open. */
    public List<GroupSummary> list(String userEmail) {
        // A round is over at its closing time, even in the moment before it is marked closed.
        return jdbc.sql("""
                        SELECT g.id, g.name, g.time_zone, g.owner_id = u.id AS owner, r.id AS round_id, r.closes_at
                        FROM app_user u
                        JOIN membership m ON m.user_id = u.id
                        JOIN lunch_group g ON g.id = m.group_id
                        LEFT JOIN lunch_round r ON r.group_id = g.id AND r.status = 'OPEN' AND r.closes_at > now()
                        WHERE u.email = ?
                        ORDER BY lower(g.name), g.id
                        """)
                .param(AuthService.normalizeEmail(userEmail))
                .query((row, rowNumber) -> {
                    OffsetDateTime closesAt = row.getObject("closes_at", OffsetDateTime.class);
                    return new GroupSummary(
                            row.getLong("id"),
                            row.getString("name"),
                            row.getString("time_zone"),
                            row.getBoolean("owner"),
                            closesAt == null
                                    ? null
                                    : new GroupSummary.OpenRound(row.getLong("round_id"), closesAt.toInstant()));
                })
                .list();
    }

    /** @throws ResourceNotFoundException if the group does not exist or the user is not a member */
    @Transactional(readOnly = true)
    public GroupDetails get(long groupId, String userEmail) {
        return describe(access.requireMember(groupId, userEmail));
    }

    GroupDetails describe(GroupMember member) {
        var todaysRound = roundRepository
                .findByGroupIdAndDate(member.groupId(), LocalDate.now(clock.withZone(member.timeZone())))
                .map(round -> new GroupDetails.TodaysRound(round.getId()))
                .orElse(null);
        return new GroupDetails(
                member.groupId(), member.groupName(), member.timeZone().getId(), member.owner(), todaysRound);
    }
}
