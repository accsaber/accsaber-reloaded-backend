package com.accsaber.backend.service.score;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.exception.ConflictException;
import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.model.entity.item.ItemSource;
import com.accsaber.backend.repository.campaign.UserCampaignScoreRepository;
import com.accsaber.backend.repository.clan.war.ClanWarHitRepository;
import com.accsaber.backend.repository.clan.war.ClanWarRepository;
import com.accsaber.backend.repository.milestone.UserMilestoneLinkRepository;
import com.accsaber.backend.repository.mission.UserMissionRepository;
import com.accsaber.backend.repository.score.ScoreRepository;
import com.accsaber.backend.service.item.ItemAwardService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class ScoreDeletionService {

    private final ScoreRepository scoreRepository;
    private final ClanWarHitRepository warHitRepository;
    private final ClanWarRepository warRepository;
    private final UserCampaignScoreRepository campaignScoreRepository;
    private final UserMilestoneLinkRepository milestoneLinkRepository;
    private final UserMissionRepository missionRepository;
    private final ItemAwardService itemAwardService;

    @Transactional
    public List<UUID> delete(Long userId, UUID mapDifficultyId) {
        List<UUID> scoreIds = scoreRepository.findIdsByUserAndDifficulty(userId, mapDifficultyId);
        if (scoreIds.isEmpty()) {
            throw new ResourceNotFoundException("Scores for user " + userId + " on difficulty " + mapDifficultyId);
        }
        refuseIfCounted(scoreIds);

        List<UUID> milestoneIds = milestoneLinkRepository.findMilestoneIdsAchievedWith(scoreIds);
        voidMissions(userId, scoreIds);
        warRepository.forgetScored(scoreIds);
        scoreRepository.nullifySupersedesReferences(scoreIds);
        scoreRepository.nullifyTopPlayReferences(scoreIds);
        scoreRepository.nullifyMilestoneScoreReferences(scoreIds);
        scoreRepository.deleteMergeScoreActions(scoreIds);
        scoreRepository.hardDeleteByIds(scoreIds);

        log.info("Deleted {} score(s) of user {} on difficulty {}", scoreIds.size(), userId, mapDifficultyId);
        return milestoneIds;
    }

    private void refuseIfCounted(List<UUID> scoreIds) {
        if (warHitRepository.existsByAttackerScore_IdInOrVictimScore_IdIn(scoreIds, scoreIds)) {
            throw new ConflictException("This score counted in a clan war hit and can't be removed");
        }
        if (campaignScoreRepository.existsByScore_IdIn(scoreIds)) {
            throw new ConflictException("This score cleared a campaign node and can't be removed");
        }
    }

    private void voidMissions(Long userId, List<UUID> scoreIds) {
        List<UUID> missionIds = missionRepository.findIdsCompletedByScores(userId, scoreIds);
        missionRepository.voidAll(missionIds);
        itemAwardService.revokeGrants(userId, ItemSource.mission, missionIds.stream().map(UUID::toString).toList());
    }
}
