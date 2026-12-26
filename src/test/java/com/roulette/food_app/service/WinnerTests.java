package com.roulette.food_app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

class WinnerTests {

    private final RoundCloser closer =
            new RoundCloser(
                    mock(JdbcClient.class), mock(RoundSnapshots.class), mock(BusinessMetrics.class), new Random(42));

    private static RoundResult.Option option(long id, long votes) {
        return new RoundResult.Option(id, "Restaurant " + id, votes);
    }

    @Test
    void mostVotesWin() {
        assertThat(closer.pickWinner(List.of(option(1, 2), option(2, 3), option(3, 0)))).isEqualTo(2);
    }

    @Test
    void nobodyWinsWithoutVotes() {
        assertThat(closer.pickWinner(List.of(option(1, 0), option(2, 0)))).isNull();
    }

    @Test
    void tiedRestaurantsWinEquallyOftenAndOthersNever() {
        Map<Long, Integer> wins = new HashMap<>();
        for (int i = 0; i < 9_000; i++) {
            wins.merge(closer.pickWinner(List.of(option(1, 6), option(2, 6), option(3, 2), option(4, 6))), 1, Integer::sum);
        }

        assertThat(wins).containsOnlyKeys(1L, 2L, 4L);
        assertThat(wins.values()).allSatisfy(count -> assertThat(count).isBetween(2_800, 3_200));
    }
}
