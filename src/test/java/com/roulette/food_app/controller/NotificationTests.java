package com.roulette.food_app.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.willDoNothing;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.roulette.food_app.ApiIT;
import com.roulette.food_app.service.NotificationSender;
import com.roulette.food_app.service.NotificationService;

class NotificationTests extends ApiIT {

    @Autowired
    private NotificationService notificationService;

    @MockitoSpyBean
    private NotificationSender sender;

    private void deliver() {
        notificationService.queueForClosedRounds();
        notificationService.sendDue();
    }

    private String inbox(User user) {
        return ok(get(user, "/api/notifications")).body().findValuesAsString("message").toString();
    }

    private String statusOf(User user) {
        return jdbc.sql("SELECT status FROM notification WHERE user_id = ?").param(user.id()).query(String.class).single();
    }

    private void letRetryTimePass() {
        jdbc.sql("UPDATE notification SET next_attempt_at = now()").update();
    }

    @Test
    void everyMemberIsToldTheWinnerOnce() {
        Team team = team42();
        long round = openRound(team);
        ok(vote(team.ben(), round, team.restaurants().get(1)));
        deliver();
        assertThat(inbox(team.ben())).isEqualTo("[]");

        ok(close(team.sam(), round));
        deliver();
        deliver();

        assertThat(inbox(team.sam())).isEqualTo("[Today's lunch: Sakura Kitchen]");
        assertThat(inbox(team.ben())).isEqualTo("[Today's lunch: Sakura Kitchen]");
        verify(sender, times(1)).send(round, team.ben().id(), "Today's lunch: Sakura Kitchen");
        verify(sender, times(1)).send(round, team.sam().id(), "Today's lunch: Sakura Kitchen");
        assertThat(inbox(signup("Eve"))).isEqualTo("[]");
    }

    @Test
    void roundWithoutVotesIsAnnouncedAsNoDecision() {
        Team team = team42();
        ok(close(team.sam(), openRound(team)));

        deliver();

        assertThat(inbox(team.ben())).isEqualTo("[No decision today]");
    }

    @Test
    void temporaryFailureIsRetriedAndDeliveredOnce() {
        Team team = team42();
        long round = openRound(team);
        ok(close(team.sam(), round));
        willThrow(new IllegalStateException("timeout")).willDoNothing().given(sender).send(anyLong(), eq(team.ben().id()), any());

        deliver();
        assertThat(statusOf(team.ben())).isEqualTo("PENDING");
        assertThat(inbox(team.ben())).isEqualTo("[]");
        deliver();
        verify(sender, times(1)).send(anyLong(), eq(team.ben().id()), any());

        letRetryTimePass();
        deliver();
        deliver();

        assertThat(statusOf(team.ben())).isEqualTo("SENT");
        assertThat(inbox(team.ben())).isEqualTo("[No decision today]");
        verify(sender, times(2)).send(anyLong(), eq(team.ben().id()), any());
        verify(sender, times(1)).send(anyLong(), eq(team.sam().id()), any());
    }

    @Test
    void permanentFailureIsSetAsideWithoutHoldingUpOthers() {
        Team team = team42();
        ok(close(team.sam(), openRound(team)));
        willThrow(new IllegalStateException("device is gone")).given(sender).send(anyLong(), eq(team.ben().id()), any());

        deliver();
        assertThat(inbox(team.sam())).isEqualTo("[No decision today]");
        for (int i = 0; i < 10; i++) {
            letRetryTimePass();
            deliver();
        }

        verify(sender, times(5)).send(anyLong(), eq(team.ben().id()), any());
        assertThat(statusOf(team.ben())).isEqualTo("FAILED");
        assertThat(jdbc.sql("SELECT last_error FROM notification WHERE user_id = ?")
                        .param(team.ben().id())
                        .query(String.class)
                        .single())
                .contains("device is gone");
        assertThat(inbox(team.ben())).isEqualTo("[]");
    }

    @Test
    void interruptedQueueingContinuesWithoutDuplicates() {
        Team team = team42();
        long round = openRound(team);
        ok(close(team.sam(), round));
        // As left behind by a server that stopped after the first member.
        jdbc.sql("""
                        INSERT INTO notification (round_id, user_id, status, attempts, next_attempt_at, created_at, updated_at)
                        VALUES (?, ?, 'SENT', 1, now(), now(), now())
                        """).params(round, team.sam().id()).update();

        deliver();

        assertThat(jdbc.sql("SELECT count(*) FROM notification").query(Long.class).single()).isEqualTo(2);
        verify(sender, never()).send(anyLong(), eq(team.sam().id()), any());
        verify(sender, times(1)).send(anyLong(), eq(team.ben().id()), any());
    }

    @Test
    void newMemberDoesNotSeeOlderResults() {
        Team team = team42();
        ok(close(team.sam(), openRound(team)));
        deliver();
        User priya = signup("Priya");
        join(team.sam(), priya, team.id());
        willDoNothing().given(sender).send(anyLong(), anyLong(), any());

        deliver();

        assertThat(inbox(priya)).isEqualTo("[]");
    }
}
