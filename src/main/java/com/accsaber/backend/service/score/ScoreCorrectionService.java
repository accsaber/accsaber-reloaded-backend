package com.accsaber.backend.service.score;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.repository.map.MapDifficultyRepository;
import com.accsaber.backend.service.item.LevelUpAwardService;
import com.accsaber.backend.service.map.MapDifficultyStatisticsService;
import com.accsaber.backend.service.milestone.MilestoneRevocationService;
import com.accsaber.backend.service.score.ScoreRecalculationService.PlayerRecalc;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ScoreCorrectionService {

    private final ScoreDeletionService scoreDeletionService;
    private final MapDifficultyRepository mapDifficultyRepository;
    private final ScoreRankingService scoreRankingService;
    private final MapDifficultyStatisticsService mapDifficultyStatisticsService;
    private final ScoreRecalculationService scoreRecalculationService;
    private final MilestoneRevocationService milestoneRevocationService;
    private final LevelUpAwardService levelUpAwardService;

    @Async("taskExecutor")
    public CompletableFuture<Void> removeScores(Long userId, UUID mapDifficultyId) {
        List<UUID> milestoneIds = scoreDeletionService.delete(userId, mapDifficultyId);
        mapDifficultyRepository.findByIdAndActiveTrueWithCategory(mapDifficultyId)
                .ifPresent(difficulty -> recalculate(userId, difficulty));
        milestoneRevocationService.revokeUnmet(userId, milestoneIds);
        levelUpAwardService.rebuildXpAfterLoss(userId);
        return CompletableFuture.completedFuture(null);
    }

    private void recalculate(Long userId, MapDifficulty difficulty) {
        scoreRankingService.reassignRanks(difficulty.getId());
        mapDifficultyStatisticsService.recalculate(difficulty, userId);
        scoreRecalculationService.recalculatePlayers(difficulty.getCategory(), Set.of(userId),
                PlayerRecalc.SCORE_REMOVAL);
    }
}
