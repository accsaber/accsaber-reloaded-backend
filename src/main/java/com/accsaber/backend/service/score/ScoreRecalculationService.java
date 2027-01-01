package com.accsaber.backend.service.score;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.Executor;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.accsaber.backend.model.dto.APResult;
import com.accsaber.backend.model.entity.Curve;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapDifficultyStatus;
import com.accsaber.backend.model.entity.score.Score;
import com.accsaber.backend.model.entity.user.UserCategoryStatistics;
import com.accsaber.backend.repository.CategoryRepository;
import com.accsaber.backend.repository.map.MapDifficultyRepository;
import com.accsaber.backend.repository.score.ScoreRepository;
import com.accsaber.backend.repository.user.UserCategoryStatisticsRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.service.map.MapDifficultyComplexityService;
import com.accsaber.backend.service.map.MapDifficultyStatisticsService;
import com.accsaber.backend.service.milestone.MilestoneEvaluationService;
import com.accsaber.backend.service.songsuggest.SongSuggestService;
import com.accsaber.backend.service.stats.OverallStatisticsService;
import com.accsaber.backend.service.stats.RankingService;
import com.accsaber.backend.service.stats.StatisticsService;
import com.accsaber.backend.util.Rounding;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class ScoreRecalculationService {

    private final ScoreRepository scoreRepository;
    private final ScoreService scoreService;
    private final StatisticsService statisticsService;
    private final OverallStatisticsService overallStatisticsService;
    private final RankingService rankingService;
    private final MapDifficultyStatisticsService mapDifficultyStatisticsService;
    private final MapDifficultyRepository mapDifficultyRepository;
    private final MapDifficultyComplexityService mapComplexityService;
    private final APCalculationService apCalculationService;
    private final XPReweightService xpReweightService;
    private final MilestoneEvaluationService milestoneEvaluationService;
    private final UserRepository userRepository;
    private final CategoryRepository categoryRepository;
    private final UserCategoryStatisticsRepository userCategoryStatisticsRepository;
    private final com.accsaber.backend.service.skill.SkillService skillService;
    private final com.accsaber.backend.repository.user.UserCategorySkillRepository userCategorySkillRepository;
    private final ScoreRankingService scoreRankingService;
    private final SongSuggestService songSuggestService;
    @Qualifier("backfillExecutor")
    private final Executor backfillExecutor;

    @Async("taskExecutor")
    public CompletableFuture<Void> recalculateDifficultyAsync(UUID mapDifficultyId) {
        MapDifficulty difficulty = mapDifficultyRepository.findByIdAndActiveTrueWithCategory(mapDifficultyId)
                .orElse(null);
        if (difficulty == null) {
            log.warn("Cannot recalculate: difficulty {} not found or inactive", mapDifficultyId);
            return CompletableFuture.completedFuture(null);
        }

        Set<Long> affected = recalculateScoreApsParallel(difficulty);

        if (affected.isEmpty()) {
            log.info("No AP changes for difficulty {}", difficulty.getId());
            return CompletableFuture.completedFuture(null);
        }

        scoreRankingService.reassignRanks(difficulty.getId());
        mapDifficultyStatisticsService.recalculate(difficulty, null);
        try {
            xpReweightService.reweightScoresForDifficulty(difficulty.getId());
        } catch (Exception e) {
            log.error("XP reweight failed for difficulty {}: {}", difficulty.getId(), e.getMessage());
        }
        recalculatePlayers(difficulty.getCategory(), affected, PlayerRecalc.AP_CHANGE);
        log.info("Recalculation complete for difficulty {} ({} users affected)", difficulty.getId(), affected.size());
        return CompletableFuture.completedFuture(null);
    }

    @Async("taskExecutor")
    public CompletableFuture<Void> recalculateBatchAsync(List<MapDifficulty> difficulties) {
        log.info("Starting batch recalculation for {} difficulties", difficulties.size());
        apCalculationService.evictAllCurveCaches();

        ConcurrentHashMap<UUID, Set<Long>> affectedByCategory = new ConcurrentHashMap<>();
        Set<UUID> overallCategoryIds = ConcurrentHashMap.newKeySet();
        AtomicInteger difficultiesDone = new AtomicInteger();

        List<CompletableFuture<Void>> futures = difficulties.stream()
                .map(difficulty -> CompletableFuture.runAsync(() -> {
                    try {
                        Set<Long> affected = recalculateRawApForDifficulty(difficulty);
                        if (!affected.isEmpty()) {
                            UUID categoryId = difficulty.getCategory().getId();
                            affectedByCategory.computeIfAbsent(
                                    categoryId, k -> ConcurrentHashMap.newKeySet())
                                    .addAll(affected);
                            if (difficulty.getCategory().isCountForOverall()) {
                                overallCategoryIds.add(categoryId);
                            }
                            scoreRankingService.reassignRanks(difficulty.getId());
                            mapDifficultyStatisticsService.recalculate(difficulty, null);
                            xpReweightService.reweightScoresForDifficulty(difficulty.getId());
                        }
                    } catch (Exception e) {
                        log.error("Batch recalc failed for difficulty {}: {}", difficulty.getId(), e.getMessage());
                    } finally {
                        int done = difficultiesDone.incrementAndGet();
                        if (done % 50 == 0) {
                            log.info("Batch recalculation: {}/{} difficulties processed", done, difficulties.size());
                        }
                    }
                }, backfillExecutor))
                .toList();

        futures.forEach(CompletableFuture::join);

        recalculatePlayers(affectedByCategory, overallCategoryIds, PlayerRecalc.AP_CHANGE);

        int totalUsers = affectedByCategory.values().stream().mapToInt(Set::size).sum();
        log.info("Batch recalculation complete for {} difficulties, {} users affected",
                difficulties.size(), totalUsers);

        songSuggestService.regenerateAsync();
        return CompletableFuture.completedFuture(null);
    }

    @Async("taskExecutor")
    public CompletableFuture<Void> recalculateAllRawApAsync() {
        doRecalculateAllRawAp();
        return CompletableFuture.completedFuture(null);
    }

    private void doRecalculateAllRawAp() {
        log.info("Starting raw AP recalculation for all ranked difficulties");
        apCalculationService.evictAllCurveCaches();

        List<MapDifficulty> difficulties = mapDifficultyRepository
                .findByStatusAndActiveTrueWithCategory(MapDifficultyStatus.RANKED);

        if (difficulties.isEmpty()) {
            log.info("No ranked difficulties found");
            return;
        }

        ConcurrentHashMap<UUID, Set<Long>> affectedByCategory = new ConcurrentHashMap<>();
        Set<UUID> overallCategoryIds = ConcurrentHashMap.newKeySet();

        List<CompletableFuture<Void>> futures = difficulties.stream()
                .map(difficulty -> CompletableFuture.runAsync(() -> {
                    try {
                        Set<Long> affected = recalculateRawApForDifficulty(difficulty);
                        if (!affected.isEmpty()) {
                            UUID categoryId = difficulty.getCategory().getId();
                            affectedByCategory.computeIfAbsent(
                                    categoryId, k -> ConcurrentHashMap.newKeySet())
                                    .addAll(affected);
                            if (difficulty.getCategory().isCountForOverall()) {
                                overallCategoryIds.add(categoryId);
                            }
                            scoreRankingService.reassignRanks(difficulty.getId());
                            mapDifficultyStatisticsService.recalculate(difficulty, null);
                            xpReweightService.reweightScoresForDifficulty(difficulty.getId());
                        }
                    } catch (Exception e) {
                        log.error("Raw AP recalc failed for difficulty {}: {}", difficulty.getId(), e.getMessage());
                    }
                }, backfillExecutor))
                .toList();

        futures.forEach(CompletableFuture::join);

        recalculatePlayers(affectedByCategory, overallCategoryIds, PlayerRecalc.AP_CHANGE);

        int totalUsers = affectedByCategory.values().stream().mapToInt(Set::size).sum();
        log.info("Raw AP recalculation complete for {} difficulties, {} users affected",
                difficulties.size(), totalUsers);
    }

    private Set<Long> recalculateRawApForDifficulty(MapDifficulty difficulty) {
        List<Score> scores = scoreRepository.findByMapDifficultyIdAndActiveTrueWithCategory(difficulty.getId());
        if (scores.isEmpty())
            return Set.of();

        if (difficulty.getMaxScore() == null || difficulty.getMaxScore() == 0)
            return Set.of();

        Double complexity = mapComplexityService.findActiveComplexity(difficulty.getId()).orElse(null);
        if (complexity == null) {
            log.warn("No active complexity for difficulty {} - skipping", difficulty.getId());
            return Set.of();
        }

        Curve scoreCurve = difficulty.getCategory().getScoreCurve();
        int maxScore = difficulty.getMaxScore();
        Set<Long> affectedUsers = new HashSet<>();

        for (Score score : scores) {
            Double accuracy = Rounding.round((double) score.getScore() / maxScore, 10);
            APResult apResult = apCalculationService.calculateRawAP(accuracy, complexity, scoreCurve);
            if (apResult.rawAP() != score.getAp()) {
                score.setAp(apResult.rawAP());
                affectedUsers.add(score.getUser().getId());
            }
        }

        scoreRepository.saveAll(scores);
        return affectedUsers;
    }

    @Async("taskExecutor")
    public CompletableFuture<Void> recalculateAllWeightedApAsync() {
        doRecalculateAllWeightedAp();
        return CompletableFuture.completedFuture(null);
    }

    private void doRecalculateAllWeightedAp() {
        log.info("Starting weighted AP recalculation for all categories");
        List<UUID> categoryIds = categoryRepository.findByActiveTrue().stream()
                .filter(c -> !"overall".equals(c.getCode()))
                .map(c -> c.getId())
                .toList();

        Set<Long> allUsers = new HashSet<>();
        for (UUID categoryId : categoryIds) {
            List<UserCategoryStatistics> stats = userCategoryStatisticsRepository
                    .findActiveByCategoryOrderByApDesc(categoryId);
            Set<Long> userIds = ConcurrentHashMap.newKeySet();
            stats.forEach(s -> userIds.add(s.getUser().getId()));

            if (userIds.isEmpty()) {
                log.info("No users with stats in category {}", categoryId);
                continue;
            }

            batchRecalculateStats(userIds, categoryId);
            rankingService.updateRankings(categoryId);
            allUsers.addAll(userIds);
            log.info("Weighted AP recalculation complete for category {} ({} users)", categoryId, userIds.size());
        }
        overallStatisticsService.updateOverallRankings();
        evaluateMilestones(allUsers);
        log.info("Weighted AP recalculation complete for all categories");
    }

    @Async("taskExecutor")
    public CompletableFuture<Void> recalculateAllApAsync() {
        log.info("Starting full AP recalculation (raw + weighted)");
        doRecalculateAllRawAp();
        doRecalculateAllWeightedAp();
        log.info("Full AP recalculation complete");
        return CompletableFuture.completedFuture(null);
    }

    private Set<Long> recalculateScoreApsParallel(MapDifficulty difficulty) {
        Double complexity = mapComplexityService.findActiveComplexity(difficulty.getId()).orElse(null);
        if (complexity == null) {
            log.warn("No active complexity for difficulty {} - skipping", difficulty.getId());
            return ConcurrentHashMap.newKeySet();
        }

        List<UUID> scoreIds = scoreRepository.findActiveIdsByMapDifficultyId(difficulty.getId());
        Set<Long> affected = ConcurrentHashMap.newKeySet();

        List<CompletableFuture<Void>> futures = scoreIds.stream()
                .map(scoreId -> CompletableFuture.runAsync(() -> {
                    try {
                        ScoreService.RecalcResult result = scoreService.recalculateScoreForBatch(scoreId,
                                difficulty, complexity);
                        if (result != null)
                            affected.add(result.userId());
                    } catch (Exception e) {
                        log.error("AP recalc failed for score {}: {}", scoreId, e.getMessage());
                    }
                }, backfillExecutor))
                .toList();

        futures.forEach(CompletableFuture::join);
        return affected;
    }

    public enum PlayerRecalc {
        AP_CHANGE(true, true, true),
        SCORE_IMPORT(false, false, true),
        SCORE_REMOVAL(true, false, false),
        MERGE(false, false, false);

        private final boolean sweepEngagedSkills;
        private final boolean rebuildAllXp;
        private final boolean evaluateMilestones;

        PlayerRecalc(boolean sweepEngagedSkills, boolean rebuildAllXp, boolean evaluateMilestones) {
            this.sweepEngagedSkills = sweepEngagedSkills;
            this.rebuildAllXp = rebuildAllXp;
            this.evaluateMilestones = evaluateMilestones;
        }
    }

    public void recalculatePlayers(Category category, Set<Long> users, PlayerRecalc scope) {
        recalculatePlayers(Map.of(category.getId(), users),
                category.isCountForOverall() ? Set.of(category.getId()) : Set.of(), scope);
    }

    public void recalculatePlayers(Map<UUID, Set<Long>> usersByCategory, Set<UUID> overallCategoryIds,
            PlayerRecalc scope) {
        if (usersByCategory.isEmpty()) {
            return;
        }
        Set<Long> allUsers = new HashSet<>();
        Set<Long> overallUsers = new HashSet<>();
        usersByCategory.forEach((categoryId, users) -> {
            allUsers.addAll(users);
            if (overallCategoryIds.contains(categoryId)) {
                overallUsers.addAll(users);
            }
        });

        recalculateCategoryStatistics(usersByCategory);
        recalculateOverallStatistics(overallUsers);
        updateRankings(usersByCategory.keySet(), !overallUsers.isEmpty());

        log.info("Batch recalculation: skills");
        recomputeSkills(usersByCategory, scope.sweepEngagedSkills);

        if (scope.rebuildAllXp) {
            log.info("Batch recalculation: rebuilding XP totals");
            userRepository.rebuildXpTotals(null);
        }

        if (scope.evaluateMilestones) {
            log.info("Batch recalculation: milestones for {} players", allUsers.size());
            evaluateMilestones(allUsers);
        }
    }

    private void recalculateCategoryStatistics(Map<UUID, Set<Long>> usersByCategory) {
        int statsTotal = usersByCategory.values().stream().mapToInt(Set::size).sum();
        log.info("Batch recalculation: category statistics for {} player and category pairs", statsTotal);
        AtomicInteger statsDone = new AtomicInteger();
        List<CompletableFuture<Void>> statsFutures = new ArrayList<>();
        usersByCategory.forEach((categoryId, users) -> {
            for (Long userId : users) {
                statsFutures.add(CompletableFuture.runAsync(() -> {
                    try {
                        statisticsService.recalculate(userId, categoryId, false, false);
                    } catch (Exception ex) {
                        log.error("Stats recalc failed for user {} category {}: {}",
                                userId, categoryId, ex.getMessage());
                    } finally {
                        int done = statsDone.incrementAndGet();
                        if (done % 500 == 0) {
                            log.info("Batch recalculation: {}/{} category statistics processed", done, statsTotal);
                        }
                    }
                }, backfillExecutor));
            }
        });
        statsFutures.forEach(CompletableFuture::join);
    }

    private void recalculateOverallStatistics(Set<Long> overallUsers) {
        log.info("Batch recalculation: overall statistics for {} players", overallUsers.size());
        List<CompletableFuture<Void>> overallFutures = overallUsers.stream()
                .map(userId -> CompletableFuture.runAsync(() -> {
                    try {
                        overallStatisticsService.recalculate(userId, false);
                    } catch (Exception ex) {
                        log.error("Overall stats recalc failed for user {}: {}", userId, ex.getMessage());
                    }
                }, backfillExecutor))
                .toList();
        overallFutures.forEach(CompletableFuture::join);
    }

    private void updateRankings(Set<UUID> categoryIds, boolean includeOverall) {
        log.info("Batch recalculation: category rankings");
        for (UUID categoryId : categoryIds) {
            try {
                rankingService.updateRankings(categoryId);
            } catch (Exception ex) {
                log.error("Category ranking update failed for {}: {}", categoryId, ex.getMessage());
            }
        }
        if (!includeOverall) {
            return;
        }
        log.info("Batch recalculation: overall rankings");
        try {
            overallStatisticsService.updateOverallRankings();
        } catch (Exception ex) {
            log.error("Overall ranking update failed: {}", ex.getMessage());
        }
    }

    private void evaluateMilestones(Set<Long> userIds) {
        AtomicInteger done = new AtomicInteger();
        List<CompletableFuture<Void>> futures = userIds.stream()
                .map(userId -> CompletableFuture.runAsync(() -> {
                    try {
                        milestoneEvaluationService.evaluateAllForUser(userId);
                    } catch (Exception ex) {
                        log.error("Milestone evaluation failed for user {}: {}", userId, ex.getMessage());
                    } finally {
                        int count = done.incrementAndGet();
                        if (count % 500 == 0) {
                            log.info("Milestone evaluation: {}/{} players processed", count, userIds.size());
                        }
                    }
                }, backfillExecutor))
                .toList();
        futures.forEach(CompletableFuture::join);
    }

    private void recomputeSkills(Map<UUID, Set<Long>> usersByCategory, boolean sweepEngaged) {
        usersByCategory.forEach((categoryId, users) -> {
            try {
                List<Long> userIds = sweepEngaged
                        ? userCategorySkillRepository.findActiveUserIdsByCategoryId(categoryId)
                        : List.copyOf(users);
                skillService.recomputeCategorySkills(categoryId, userIds);
                log.info("Recomputed skills for {} players in category {} after AP changes", userIds.size(),
                        categoryId);
            } catch (Exception ex) {
                log.error("Skill resweep failed for category {}: {}", categoryId, ex.getMessage());
            }
        });
    }

    private void batchRecalculateStats(Set<Long> userIds, UUID categoryId) {
        List<CompletableFuture<Void>> futures = userIds.stream()
                .map(userId -> CompletableFuture.runAsync(() -> {
                    try {
                        statisticsService.recalculate(userId, categoryId, false);
                    } catch (Exception e) {
                        log.error("Stats recalc failed for user {}: {}", userId, e.getMessage());
                    }
                }, backfillExecutor))
                .toList();

        futures.forEach(CompletableFuture::join);
    }
}
