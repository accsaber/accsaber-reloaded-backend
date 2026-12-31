package com.accsaber.backend.service.mission;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.ToDoubleFunction;

import org.springframework.stereotype.Component;

import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.repository.score.PlayRepository;
import com.accsaber.backend.repository.score.PlayRepository.PlayCycle;
import com.accsaber.backend.repository.score.ScoreRepository;
import com.accsaber.backend.repository.score.ScoreRepository.ScoreCycle;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class MissionPace {

    static final int WEEKS_BACK = 12;
    static final int MIN_WEEKS_BACK = 3;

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
        return pacedUpToMax(request, usual(scoreCycles(request), ScoreCycle::getPlays));
    }

    int pbs(MissionRequest request) {
        return paced(request, usualPbs(request));
    }

    int dailyPbs(MissionRequest request) {
        return pacedUpToMax(request, usualPbs(request));
    }

    double usualPbs(MissionRequest request) {
        return usual(scoreCycles(request), ScoreCycle::getPbs);
    }

    double usualXp(MissionRequest request) {
        return usual(scoreCycles(request), ScoreCycle::getXp);
    }

    int completedPlays(MissionRequest request) {
        return pacedUpToMax(request, usual(playCycles(request), PlayCycle::getCompleted));
    }

    int playsInARow(MissionRequest request) {
        return pacedUpToMax(request, usual(playCycles(request), PlayCycle::getInARow));
    }

    int minutes(MissionRequest request) {
        return pacedUpToMax(request, usual(playCycles(request), cycle -> cycle.getSeconds() / 60.0));
    }

    private static int pacedUpToMax(MissionRequest request, double usual) {
        return paced(request, Math.min(usual, request.maxCount() / share(MissionBand.extreme)));
    }

    private static int paced(MissionRequest request, double usual) {
        int min = request.minCount();
        return Math.clamp(Math.round((usual > 0 ? usual : min) * share(request.band())), min, request.maxCount());
    }

    private static double share(MissionBand band) {
        return switch (band) {
            case easy -> 0.5;
            case medium -> 0.8;
            case hard -> 1.3;
            case extreme -> 2.0;
        };
    }

    public static <T> double usual(List<T> cycles, ToDoubleFunction<T> amount) {
        double[] active = cycles.stream().mapToDouble(amount).filter(n -> n > 0).sorted().toArray();
        return active.length < MIN_CYCLES ? 0
                : (active[(active.length - 1) / 2] + active[active.length / 2]) / 2;
    }

    static <T> T reachedIn(double share, List<T> weeksBestFirst) {
        return weeksBestFirst.get((int) Math.ceil(weeksBestFirst.size() * share) - 1);
    }

    private List<ScoreCycle> scoreCycles(MissionRequest request) {
        Window window = Window.of(request);
        return scoreRepository.findCycles(List.of(request.userId()), window.categoryId(), window.since(), window.until(),
                window.cycleSeconds());
    }

    private List<PlayCycle> playCycles(MissionRequest request) {
        Window window = Window.of(request);
        return playRepository.findCycles(List.of(request.userId()), window.categoryId(), window.since(), window.until(),
                window.cycleSeconds());
    }
}
