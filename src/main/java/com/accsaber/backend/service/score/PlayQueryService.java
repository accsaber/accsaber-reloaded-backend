package com.accsaber.backend.service.score;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.ToLongFunction;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.model.dto.response.ModifierResponse;
import com.accsaber.backend.model.dto.response.map.MapPlaysResponse;
import com.accsaber.backend.model.dto.response.map.MapPlaysResponse.Stop;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse;
import com.accsaber.backend.model.dto.response.score.PlayNoteResponse;
import com.accsaber.backend.model.dto.response.score.PlayResponse;
import com.accsaber.backend.model.entity.score.PlayEndType;
import com.accsaber.backend.model.entity.user.UserSettingKey;
import com.accsaber.backend.repository.score.PlayRepository;
import com.accsaber.backend.repository.score.PlayRepository.PlayCount;
import com.accsaber.backend.repository.score.PlayRepository.PlayView;
import com.accsaber.backend.service.infra.ModifierService;
import com.accsaber.backend.service.map.NoteLayoutService;
import com.accsaber.backend.service.player.DuplicateUserService;
import com.accsaber.backend.service.player.UserRelationService;
import com.accsaber.backend.util.Chart;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlayQueryService {

    record PlayedChart(PlayView view, PlayResponse summary, Chart chart) {
    }

    private final PlayRepository playRepository;
    private final NoteLayoutService noteLayoutService;
    private final DuplicateUserService duplicateUserService;
    private final UserRelationService userRelationService;
    private final ModifierService modifierService;

    public Page<PlayResponse> findByUser(Long userId, UUID mapDifficultyId, Long viewerUserId, Pageable pageable) {
        Long playerId = duplicateUserService.resolvePrimaryUserId(userId);
        Page<PlayView> plays = playRepository.findByUser(playerId, mapDifficultyId,
                seesEveryPlay(viewerUserId, playerId), ScoreService.PLAY_MATCH_WINDOW.toSeconds(),
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
        Map<UUID, Chart> charts = noteLayoutService.findCharts(plays.stream()
                .map(play -> play.getPlay().getMapDifficultyId())
                .distinct()
                .toList());
        List<ModifierResponse> modifiers = modifierService.findAllActive();
        return plays.map(
                play -> PlayMapper.toResponse(play, charts.get(play.getPlay().getMapDifficultyId()), modifiers));
    }

    public PlayDetailResponse findDetail(Long userId, Instant endedAt, Long viewerUserId) {
        PlayView play = requireVisible(userId, endedAt, viewerUserId);
        return PlayMapper.toDetail(play, chartOf(play), modifierService.findAllActive());
    }

    public List<PlayNoteResponse> findNotes(Long userId, Instant endedAt, Long viewerUserId) {
        PlayView play = requireVisible(userId, endedAt, viewerUserId);
        return PlayMapper.toNotes(play.getPlay(), chartOf(play));
    }

    public PlayedChart findPlayed(Long userId, Instant endedAt, Long viewerUserId) {
        PlayView play = requireVisible(userId, endedAt, viewerUserId);
        Chart chart = chartOf(play);
        return new PlayedChart(play, PlayMapper.toResponse(play, chart, modifierService.findAllActive()), chart);
    }

    public Optional<UUID> findReplayId(Long userId, Instant endedAt, Long viewerUserId) {
        return Optional.ofNullable(requireVisible(userId, endedAt, viewerUserId).getPlay().getReplayId());
    }

    private Chart chartOf(PlayView play) {
        UUID mapDifficultyId = play.getPlay().getMapDifficultyId();
        return noteLayoutService.findCharts(List.of(mapDifficultyId)).get(mapDifficultyId);
    }

    private PlayView requireVisible(Long userId, Instant endedAt, Long viewerUserId) {
        Long playerId = duplicateUserService.resolvePrimaryUserId(userId);
        Duration window = ScoreService.PLAY_MATCH_WINDOW;
        boolean everyPlay = seesEveryPlay(viewerUserId, playerId);
        return playRepository
                .findEndedBetween(playerId, endedAt.minus(window), endedAt.plus(window), window.toSeconds()).stream()
                .filter(view -> everyPlay || view.getScored())
                .min(Comparator.comparing(view -> Duration.between(view.getPlay().getEndedAt(), endedAt).abs()))
                .orElseThrow(() -> new ResourceNotFoundException("Play", endedAt));
    }

    public MapPlaysResponse findByMap(UUID mapDifficultyId) {
        List<PlayCount> counts = playRepository.countByMap(mapDifficultyId);
        return new MapPlaysResponse(sum(counts, PlayCount::getPlays),
                sum(counts.stream().filter(PlayQueryService::isCompleted).toList(), PlayCount::getPlays),
                sum(counts, PlayCount::getLastDay),
                sum(counts, PlayCount::getLastWeek),
                counts.stream()
                        .filter(count -> !isCompleted(count))
                        .map(count -> new Stop(count.getPosition(), count.getEndType(), count.getPlays()))
                        .toList());
    }

    private boolean seesEveryPlay(Long viewerUserId, Long playerId) {
        return userRelationService.canView(viewerUserId, playerId, UserSettingKey.PRIVACY_PLAYS_VISIBILITY);
    }

    private static boolean isCompleted(PlayCount count) {
        return count.getEndType() == PlayEndType.completed;
    }

    private static long sum(List<PlayCount> counts, ToLongFunction<PlayCount> column) {
        return counts.stream().mapToLong(column).sum();
    }
}
