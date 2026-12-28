package com.accsaber.backend.service.score;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.ToLongFunction;
import java.util.stream.Stream;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.request.score.PlayFilter;
import com.accsaber.backend.model.dto.response.ModifierResponse;
import com.accsaber.backend.model.dto.response.map.MapPlaysResponse;
import com.accsaber.backend.model.dto.response.map.MapPlaysResponse.Stop;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse;
import com.accsaber.backend.model.dto.response.score.PlayNoteResponse;
import com.accsaber.backend.model.dto.response.score.PlayResponse;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.score.Play;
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

    public record PlayedNotes(PlayResponse play, String categoryCode, List<PlayNoteResponse> notes, UUID replayId,
            int[] lastTime, List<List<PlayNoteResponse>> otherMaps) {

        public PlayedNotes mirrored() {
            return new PlayedNotes(play, categoryCode, PlayMapper.mirrored(notes), replayId, lastTime,
                    otherMaps.stream().map(PlayMapper::mirrored).toList());
        }
    }

    private static final int OTHER_MAPS = 10;
    private static final PageRequest OTHER_MAPS_PLAYS = PageRequest.of(0, 4 * OTHER_MAPS);

    private final PlayRepository playRepository;
    private final NoteLayoutService noteLayoutService;
    private final DuplicateUserService duplicateUserService;
    private final UserRelationService userRelationService;
    private final ModifierService modifierService;

    public Page<PlayResponse> findByUser(Long userId, UUID mapDifficultyId, PlayFilter filter, Long viewerUserId,
            Pageable pageable) {
        Long playerId = duplicateUserService.resolvePrimaryUserId(userId);
        Pageable page = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
        Sort.Order byAccuracy = pageable.getSort().getOrderFor("accuracy");
        boolean readsNotes = filter.readsNotes() || byAccuracy != null;
        if (readsNotes && mapDifficultyId == null) {
            throw new ValidationException("mapDifficultyId",
                    "Required to filter by full combo or to filter or sort by accuracy");
        }
        Page<PlayResponse> plays = toResponses(playRepository.findByUser(playerId, mapDifficultyId, filter.endType(),
                seesEveryPlay(viewerUserId, playerId), ScoreService.PLAY_MATCH_WINDOW.toSeconds(),
                readsNotes ? Pageable.unpaged() : page));
        return readsNotes ? narrow(plays, filter, byAccuracy, page) : plays;
    }

    private static Page<PlayResponse> narrow(Page<PlayResponse> plays, PlayFilter filter, Sort.Order byAccuracy,
            Pageable page) {
        Stream<PlayResponse> matching = plays.stream().filter(play -> matches(play, filter));
        List<PlayResponse> narrowed = (byAccuracy == null ? matching : matching.sorted(accuracyOrder(byAccuracy)))
                .toList();
        return new PageImpl<>(narrowed.stream().skip(page.getOffset()).limit(page.getPageSize()).toList(), page,
                narrowed.size());
    }

    private Page<PlayResponse> toResponses(Page<PlayView> plays) {
        Map<UUID, Chart> charts = noteLayoutService.findCharts(plays.stream()
                .map(play -> play.getPlay().getMapDifficultyId())
                .distinct()
                .toList());
        List<ModifierResponse> modifiers = modifierService.findAllActive();
        return plays.map(
                play -> PlayMapper.toResponse(play, charts.get(play.getPlay().getMapDifficultyId()), modifiers));
    }

    private static boolean matches(PlayResponse play, PlayFilter filter) {
        if (filter.fullCombo() && !isFullCombo(play)) {
            return false;
        }
        if (!filter.hasAccuracyRange()) {
            return true;
        }
        Double accuracy = finalAccuracy(play);
        return accuracy != null
                && (filter.minAccuracy() == null || accuracy >= filter.minAccuracy())
                && (filter.maxAccuracy() == null || accuracy <= filter.maxAccuracy());
    }

    private static boolean isFullCombo(PlayResponse play) {
        return play.endType() == PlayEndType.completed
                && play.misses() + play.badCuts() + play.bombHits() == 0
                && (play.wallHits() == null || play.wallHits() == 0);
    }

    private static Double finalAccuracy(PlayResponse play) {
        return play.endType() == PlayEndType.completed ? play.accuracy() : null;
    }

    private static Comparator<PlayResponse> accuracyOrder(Sort.Order order) {
        Comparator<Double> direction = order.isAscending() ? Comparator.naturalOrder() : Comparator.reverseOrder();
        return Comparator.comparing(PlayQueryService::finalAccuracy, Comparator.nullsLast(direction));
    }

    public PlayDetailResponse findDetail(Long userId, Instant endedAt, Long viewerUserId) {
        PlayView play = requireVisible(userId, endedAt, viewerUserId);
        return PlayMapper.toDetail(play, chartOf(play), modifierService.findAllActive());
    }

    public List<PlayNoteResponse> findNotes(Long userId, Instant endedAt, Long viewerUserId) {
        PlayView play = requireVisible(userId, endedAt, viewerUserId);
        return PlayMapper.toNotes(play.getPlay(), chartOf(play));
    }

    public PlayedNotes findPlayedNotes(Long userId, Instant endedAt, Long viewerUserId) {
        PlayedChart played = findPlayed(userId, endedAt, viewerUserId);
        Play play = played.view().getPlay();
        Category category = played.view().getMapDifficulty().getCategory();
        boolean everyPlay = seesEveryPlay(viewerUserId, play.getUserId());
        return new PlayedNotes(played.summary(), category == null ? null : category.getCode(),
                PlayMapper.toNotes(play, played.chart()), play.getReplayId(),
                playRepository.findCutsBefore(play.getUserId(), play.getMapDifficultyId(), play.getEndedAt(),
                        everyPlay, ScoreService.PLAY_MATCH_WINDOW.toSeconds())
                        .map(PlayNotes::points).orElse(null),
                notesOnOtherMaps(play, everyPlay));
    }

    private List<List<PlayNoteResponse>> notesOnOtherMaps(Play play, boolean everyPlay) {
        Map<UUID, Play> newest = new LinkedHashMap<>();
        playRepository.findOnOtherMapsBefore(play.getUserId(), play.getMapDifficultyId(), play.getEndedAt(),
                everyPlay, ScoreService.PLAY_MATCH_WINDOW.toSeconds(), OTHER_MAPS_PLAYS)
                .forEach(other -> newest.putIfAbsent(other.getMapDifficultyId(), other));
        List<Play> others = newest.values().stream().limit(OTHER_MAPS).toList();
        Map<UUID, Chart> charts = noteLayoutService.findCharts(others.stream().map(Play::getMapDifficultyId).toList());
        return others.stream().map(other -> PlayMapper.toNotes(other, charts.get(other.getMapDifficultyId())))
                .toList();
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
        return noteLayoutService.findChart(play.getPlay().getMapDifficultyId()).orElseThrow();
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
