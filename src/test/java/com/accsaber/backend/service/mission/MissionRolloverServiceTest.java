package com.accsaber.backend.service.mission;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.accsaber.backend.model.entity.mission.MissionPool;

class MissionRolloverServiceTest {

    private final MissionRolloverService service = new MissionRolloverService();

    @ParameterizedTest(name = "{0} belongs to {1}")
    @CsvSource({ "2026-12-28T03:59:59, 2026-12-27", "2026-12-28T04:00:00, 2026-12-28" })
    void aDayGoesFromFourToFour(LocalDateTime at, LocalDate day) {
        Instant now = at.atZone(ZoneId.systemDefault()).toInstant();

        assertThat(service.dayOf(now)).isEqualTo(day);
        assertThat(service.nextRollover(MissionPool.daily, now))
                .isEqualTo(day.plusDays(1).atTime(4, 0).atZone(ZoneId.systemDefault()).toInstant());
    }

    @ParameterizedTest(name = "{0} is in the week of {1}")
    @CsvSource({ "2026-12-28T03:59:59, 2026-12-21", "2026-12-28T04:00:00, 2026-12-28" })
    void aWeekStartsOnMondayAtFour(LocalDateTime at, LocalDate monday) {
        assertThat(service.weekStart(at.atZone(ZoneId.systemDefault()).toInstant()))
                .isEqualTo(monday.atTime(4, 0).atZone(ZoneId.systemDefault()).toInstant());
    }
}
