package com.accsaber.backend.service.mission;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.function.ToDoubleFunction;

import org.springframework.stereotype.Component;

import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.repository.score.PlayRepository;
import com.accsaber.backend.repository.score.PlayRepository.PlayCycle;
import com.accsaber.backend.repository.score.ScoreRepository;
import com.accsaber.backend.repository.score.ScoreRepository.ScoreCycle;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
class MissionPace {

    private static final int DAYS = 30;
    private static final int WEEKS = 4;
    private static final int MIN_CYCLES = 2;

    private final ScoreRepository scoreRepository;
    private final PlayRepository playRepository;

    private record Window(UUID categoryId, Instant since, Instant until, long cycleSeconds) {

        static Window of(MissionRequest request) {
            boolean daily = request.draw().pool() == MissionPool.daily;
            Duration cycle = Duration.ofDays(daily ? 1 : 7);
            Instant until = request.draw().expiresAt().minus(cycle);
            return new Window(request.category() == null ? null : request.category().getId(),
                    until.minus(cycle.multipliedBy(daily ? DAYS : WEEKS)), until, cycle.toSeconds());
        }
    }

    int plays(MissionRequest request) {
        return paced(request, median(scoreCycles(request), ScoreCycle::getPlays));
    }

    int pbs(MissionRequest request) {
        return paced(request, median(scoreCycles(request), ScoreCycle::getPbs));
    }

    double usualXp(MissionRequest request) {
        return median(scoreCycles(request), ScoreCycle::getXp).orElse(0);
    }

    int completedPlays(MissionRequest request) {
        return paced(request, median(playCycles(request), PlayCycle::getCompleted));
    }

    int playsInARow(MissionRequest request) {
        return paced(request, median(playCycles(request), PlayCycle::getInARow));
    }

    int minutes(MissionRequest request) {
        return paced(request, median(playCycles(request), cycle -> cycle.getSeconds() / 60.0));
    }

    private static int paced(MissionRequest request, OptionalDouble usual) {
        double share = switch (request.band()) {
            case easy -> 0.5;
            case medium -> 0.8;
            case hard -> 1.3;
            case extreme -> 2.0;
        };
        int min = request.minCount();
        Integer max = request.template().getTargetCountMax();
        return Math.clamp(Math.round(usual.orElse(min) * share), min, max != null ? max : Integer.MAX_VALUE);
    }

    private static <T> OptionalDouble median(List<T> cycles, ToDoubleFunction<T> amount) {
        double[] active = cycles.stream().mapToDouble(amount).filter(n -> n > 0).sorted().toArray();
        return active.length < MIN_CYCLES ? OptionalDouble.empty()
                : OptionalDouble.of((active[(active.length - 1) / 2] + active[active.length / 2]) / 2);
    }

    private List<ScoreCycle> scoreCycles(MissionRequest request) {
        Window window = Window.of(request);
        return scoreRepository.findCycles(request.userId(), window.categoryId(), window.since(), window.until(),
                window.cycleSeconds());
    }

    private List<PlayCycle> playCycles(MissionRequest request) {
        Window window = Window.of(request);
        return playRepository.findCycles(request.userId(), window.categoryId(), window.since(), window.until(),
                window.cycleSeconds());
    }
}
