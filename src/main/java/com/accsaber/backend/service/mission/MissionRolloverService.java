package com.accsaber.backend.service.mission;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;

import org.springframework.stereotype.Component;

import com.accsaber.backend.model.entity.mission.MissionPool;

@Component
public class MissionRolloverService {

    private static final LocalTime ROLLOVER = LocalTime.of(4, 0);

    public LocalDate dayOf(Instant now) {
        LocalDateTime local = now.atZone(ZoneId.systemDefault()).toLocalDateTime();
        return local.toLocalTime().isBefore(ROLLOVER) ? local.toLocalDate().minusDays(1) : local.toLocalDate();
    }

    public Instant nextRollover(MissionPool pool, Instant now) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDateTime nextDaily = dayOf(now).plusDays(1).atTime(ROLLOVER);

        return switch (pool) {
            case daily -> nextDaily.atZone(zone).toInstant();
            case weekly, clan -> nextDaily
                    .with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY))
                    .atZone(zone).toInstant();
            case event, community -> nextDaily.plusYears(10).atZone(zone).toInstant();
        };
    }

    public Instant weekStart(Instant now) {
        return dayOf(now).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .atTime(ROLLOVER).atZone(ZoneId.systemDefault()).toInstant();
    }

    public long deterministicSeed(Long userId, LocalDate date, MissionPool pool) {
        long base = (long) date.getYear() * 1000 + date.getDayOfYear();
        return (userId ^ Long.rotateLeft(base, 17)) * 0x9E3779B97F4A7C15L
                ^ pool.ordinal();
    }
}
