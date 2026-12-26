package com.roulette.food_app.service;

import java.security.SecureRandom;
import java.util.Base64;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.roulette.food_app.exception.NotAllowedException;
import com.roulette.food_app.exception.ResourceNotFoundException;

/** Lets owners invite people to their group, and people join with the invite (UC-005, BR-13). */
@Service
public class InvitationService {

    /** 128 bits, so that a code can't be found by guessing. */
    private static final int CODE_BYTES = 16;

    private final JdbcClient jdbc;
    private final GroupAccess access;
    private final MyGroupsService myGroupsService;
    private final BusinessMetrics metrics;
    private final SecureRandom random = new SecureRandom();

    public InvitationService(JdbcClient jdbc, GroupAccess access, MyGroupsService myGroupsService, BusinessMetrics metrics) {
        this.jdbc = jdbc;
        this.access = access;
        this.myGroupsService = myGroupsService;
        this.metrics = metrics;
    }

    /**
     * Returns the group's invite code, and creates it the first time.
     *
     * @param replace whether to create a new code, after which the old one no longer works
     * @throws ResourceNotFoundException if the group does not exist or the user is not a member
     * @throws NotAllowedException if the user is not the owner
     */
    @Transactional
    public String invite(long groupId, String userEmail, boolean replace) {
        access.requireOwner(groupId, userEmail);
        // The condition is part of the update, so two first requests agree on one code.
        jdbc.sql("""
                        UPDATE lunch_group SET invite_code = ?, updated_at = now()
                        WHERE id = ? AND (invite_code IS NULL OR ?)
                        """)
                .params(newCode(), groupId, replace)
                .update();
        return jdbc.sql("SELECT invite_code FROM lunch_group WHERE id = ?")
                .param(groupId)
                .query(String.class)
                .single();
    }

    /**
     * Makes the user a member of the code's group. Does nothing if they already are.
     *
     * @throws ResourceNotFoundException if no group has this code
     */
    @Transactional
    public GroupDetails join(String code, String userEmail) {
        long groupId = jdbc.sql("SELECT id FROM lunch_group WHERE invite_code = ?")
                .param(code)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new ResourceNotFoundException("This invite link is not valid"));
        int joined = jdbc.sql("""
                        INSERT INTO membership (group_id, user_id, created_at, updated_at)
                        SELECT ?, id, now(), now() FROM app_user WHERE email = ?
                        ON CONFLICT (group_id, user_id) DO NOTHING
                        """)
                .params(groupId, AuthService.normalizeEmail(userEmail))
                .update();
        if (joined == 1) {
            metrics.memberJoined();
        }
        return myGroupsService.get(groupId, userEmail);
    }

    private String newCode() {
        byte[] bytes = new byte[CODE_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
