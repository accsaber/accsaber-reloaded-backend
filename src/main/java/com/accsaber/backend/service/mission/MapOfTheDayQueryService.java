package com.accsaber.backend.service.mission;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.model.dto.response.mission.MapOfTheDayResponse;
import com.accsaber.backend.model.dto.response.mission.MapOfTheDayScoreResponse;
import com.accsaber.backend.model.entity.mission.MapOfTheDay;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.score.Score;
import com.accsaber.backend.repository.mission.MapOfTheDayRepository;
import com.accsaber.backend.repository.mission.MissionContributionRepository;
import com.accsaber.backend.repository.mission.MissionContributionRepository.ContributionView;
import com.accsaber.backend.service.clan.ClanRefCache;
import com.accsaber.backend.service.map.MapService;
import com.accsaber.backend.service.score.APCalculationService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MapOfTheDayQueryService {

    private final MapOfTheDayRepository mapOfTheDayRepository;
    private final MissionContributionRepository contributionRepository;
    private final MissionRolloverService rolloverService;

    public MapOfTheDayResponse today(Long viewerId) {
        LocalDate day = today();
        MapOfTheDay today = mapOfTheDayRepository.findByDayAndMissionIsNotNull(day)
                .orElseThrow(() -> new ResourceNotFoundException("MapOfTheDay", day));
        return responses(List.of(today), viewerId).getFirst();
    }

    public Page<MapOfTheDayResponse> history(Long viewerId, Pageable pageable) {
        Page<MapOfTheDay> page = mapOfTheDayRepository.findByDayBeforeAndMissionIsNotNullOrderByDayDesc(today(),
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
        return new PageImpl<>(responses(page.getContent(), viewerId), page.getPageable(), page.getTotalElements());
    }

    public List<MapOfTheDayResponse> upcoming() {
        return responses(mapOfTheDayRepository.findByDayAfterOrderByDay(today()), null);
    }

    public Page<MapOfTheDayScoreResponse> leaderboard(LocalDate day, Pageable pageable) {
        MapOfTheDay entry = mapOfTheDayRepository.findByDayAndMissionIsNotNull(day)
                .orElseThrow(() -> new ResourceNotFoundException("MapOfTheDay", day));
        Integer maxScore = entry.getMapDifficulty().getMaxScore();
        Page<Score> page = mapOfTheDayRepository.findBestScores(day,
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
        List<Score> scores = page.getContent();
        return new PageImpl<>(IntStream.range(0, scores.size())
                .mapToObj(i -> toScoreResponse(scores.get(i), pageable.getOffset() + i + 1, maxScore)).toList(),
                page.getPageable(), page.getTotalElements());
    }

    private LocalDate today() {
        return rolloverService.dayOf(Instant.now());
    }

    private List<MapOfTheDayResponse> responses(List<MapOfTheDay> days, Long viewerId) {
        if (viewerId == null) {
            return days.stream().map(day -> toResponse(day, null)).toList();
        }
        Set<UUID> finished = contributionRepository.findContributionsByUser(viewerId,
                days.stream().map(day -> day.getMission().getId()).toList()).stream()
                .map(ContributionView::getMissionId).collect(Collectors.toSet());
        return days.stream().map(day -> toResponse(day, finished.contains(day.getMission().getId()))).toList();
    }

    static MapOfTheDayResponse toResponse(MapOfTheDay entry, Boolean finished) {
        UserMission mission = entry.getMission();
        return new MapOfTheDayResponse(entry.getDay(), MapService.toPublicDifficultyResponse(entry.getMapDifficulty()),
                mission == null ? null : mission.getProgressCount(),
                mission == null ? null : MapOfTheDayService.xpEach(mission),
                mission == null ? null : mission.getTemplate().getEventTargets().maxXp(),
                mission == null ? null : mission.getExpiresAt(),
                finished);
    }

    private static MapOfTheDayScoreResponse toScoreResponse(Score score, long rank, Integer maxScore) {
        return new MapOfTheDayScoreResponse(rank, ClanRefCache.playerRef(score.getUser()), score.getId(),
                score.getScore(), APCalculationService.computeAccuracy(score.getScore(), maxScore),
                score.getTimeSet());
    }
}
