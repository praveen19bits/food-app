package com.roulette.food_app.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.ZoneId;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.roulette.food_app.exception.NotAllowedException;
import com.roulette.food_app.exception.ResourceNotFoundException;

/**
 * Decides who may see and change a group and its rounds. Every service asks here first.
 *
 * <p>An outsider gets the same answer for a group they are not in as for one that does not
 * exist, so that the answer does not reveal the group (UC-005). A member who tries something
 * reserved for the owner (BR-01, BR-04, BR-12) already knows the group and is told so.
 *
 * <p>Users are identified by the email in their session, never by an ID from the request.
 */
@Component
public class GroupAccess {

    private static final String MEMBER_COLUMNS =
            "SELECT u.id AS user_id, g.id AS group_id, g.name, g.time_zone, g.owner_id = u.id AS owner";

    private final JdbcClient jdbc;

    public GroupAccess(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @throws ResourceNotFoundException if the group does not exist or the user is not a member */
    public GroupMember requireMember(long groupId, String email) {
        return jdbc.sql(MEMBER_COLUMNS + """
                         FROM app_user u
                        JOIN membership m ON m.user_id = u.id
                        JOIN lunch_group g ON g.id = m.group_id
                        WHERE u.email = ? AND m.group_id = ?
                        """)
                .params(AuthService.normalizeEmail(email), groupId)
                .query(GroupAccess::toMember)
                .optional()
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
    }

    /**
     * @throws ResourceNotFoundException if the group does not exist or the user is not a member
     * @throws NotAllowedException if the user is a member but not the owner
     */
    public GroupMember requireOwner(long groupId, String email) {
        return ownerOnly(requireMember(groupId, email));
    }

    /** @throws ResourceNotFoundException if the round does not exist or the user is not in its group */
    public GroupMember requireRoundMember(long roundId, String email) {
        return jdbc.sql(MEMBER_COLUMNS + """
                         FROM lunch_round r
                        JOIN lunch_group g ON g.id = r.group_id
                        JOIN membership m ON m.group_id = r.group_id
                        JOIN app_user u ON u.id = m.user_id
                        WHERE u.email = ? AND r.id = ?
                        """)
                .params(AuthService.normalizeEmail(email), roundId)
                .query(GroupAccess::toMember)
                .optional()
                .orElseThrow(() -> new ResourceNotFoundException("Round not found"));
    }

    /**
     * @throws ResourceNotFoundException if the round does not exist or the user is not in its group
     * @throws NotAllowedException if the user is a member but not the owner
     */
    public GroupMember requireRoundOwner(long roundId, String email) {
        return ownerOnly(requireRoundMember(roundId, email));
    }

    private static GroupMember ownerOnly(GroupMember member) {
        if (!member.owner()) {
            throw new NotAllowedException("Only the group's owner can do this");
        }
        return member;
    }

    private static GroupMember toMember(ResultSet row, int rowNumber) throws SQLException {
        return new GroupMember(
                row.getLong("user_id"),
                row.getLong("group_id"),
                row.getString("name"),
                ZoneId.of(row.getString("time_zone")),
                row.getBoolean("owner"));
    }
}
