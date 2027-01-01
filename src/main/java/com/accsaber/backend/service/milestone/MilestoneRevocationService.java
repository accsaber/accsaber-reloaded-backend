package com.accsaber.backend.service.milestone;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.model.entity.item.ItemSource;
import com.accsaber.backend.model.entity.milestone.Milestone;
import com.accsaber.backend.model.entity.milestone.UserMilestoneSetBonus;
import com.accsaber.backend.repository.milestone.MilestoneRepository;
import com.accsaber.backend.repository.milestone.UserMilestoneLinkRepository;
import com.accsaber.backend.repository.milestone.UserMilestoneSetBonusRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.service.item.ItemAwardService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class MilestoneRevocationService {

    private final MilestoneRepository milestoneRepository;
    private final UserMilestoneLinkRepository milestoneLinkRepository;
    private final UserMilestoneSetBonusRepository setBonusRepository;
    private final UserRepository userRepository;
    private final MilestoneEvaluationService milestoneEvaluationService;
    private final ItemAwardService itemAwardService;

    @Transactional
    public void revokeUnmet(Long userId, List<UUID> milestoneIds) {
        userRepository.lockById(userId);
        List<UUID> unmetIds = milestoneEvaluationService
                .findUnmet(userId, milestoneRepository.findAllById(milestoneIds)).stream()
                .map(Milestone::getId)
                .toList();
        List<UserMilestoneSetBonus> bonuses = setBonusRepository.findClaimedWith(userId, unmetIds);

        setBonusRepository.deleteAllInBatch(bonuses);
        milestoneLinkRepository.deleteByUser_IdAndMilestone_IdIn(userId, unmetIds);
        itemAwardService.revokeGrants(userId, ItemSource.milestone, unmetIds.stream().map(UUID::toString).toList());
        itemAwardService.revokeGrants(userId, ItemSource.milestone_set, bonuses.stream()
                .map(bonus -> bonus.getMilestoneSet().getId().toString())
                .toList());
        log.info("Took back {} milestone(s) and {} set bonus(es) from user {}", unmetIds.size(), bonuses.size(),
                userId);
    }
}
