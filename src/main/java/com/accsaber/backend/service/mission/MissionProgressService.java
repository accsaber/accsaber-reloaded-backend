package com.accsaber.backend.service.mission;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.model.dto.EventMissionTargets;
import com.accsaber.backend.model.dto.response.mission.MissionCompletedResponse;
import com.accsaber.backend.model.dto.response.score.ScoreResponse;
import com.accsaber.backend.model.entity.campaign.CampaignStatus;
import com.accsaber.backend.model.entity.item.ItemSource;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionProgressAxis;
import com.accsaber.backend.model.entity.mission.MissionStatus;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionTrigger;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.model.event.CampaignCompletedEvent;
import com.accsaber.backend.model.event.MissionCompletedEvent;
import com.accsaber.backend.model.event.ScoreImportedEvent;
import com.accsaber.backend.model.event.ScorePausesKnownEvent;
import com.accsaber.backend.model.event.ScoreSubmittedEvent;
import com.accsaber.backend.model.event.SharedMissionCompletedEvent;
import com.accsaber.backend.repository.mission.MissionContributionRepository;
import com.accsaber.backend.repository.mission.UserEventProfileRepository;
import com.accsaber.backend.repository.mission.UserMissionRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.service.clan.ClanMissionService;
import com.accsaber.backend.service.clan.ClanRefCache;
import com.accsaber.backend.service.infra.ModifierCacheService;
import com.accsaber.backend.service.item.ItemAwardService;
import com.accsaber.backend.service.item.LevelUpAwardService;
import com.accsaber.backend.util.Rounding;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class MissionProgressService {

    private static final Logger log = LoggerFactory.getLogger(MissionProgressService.class);

    private final UserMissionRepository userMissionRepository;
    private final MissionContributionRepository contributionRepository;
    private final UserEventProfileRepository eventProfileRepository;
    private final LevelUpAwardService levelUpAwardService;
    private final ItemAwardService itemAwardService;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final EventMissionService eventMissionService;
    private final ModifierCacheService modifierCacheService;
    private final ClanMissionService clanMissionService;
    private final MissionScoreEvaluator scoreEvaluator;

    @Value("${accsaber.missions.enabled:false}")
    private boolean missionsEnabled;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onScoreSubmitted(ScoreSubmittedEvent event) {
        evaluateAllForUser(event.score(), mission -> true);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onScoreImported(ScoreImportedEvent event) {
        ScoreResponse score = event.score();
        userMissionRepository.findActiveByUserForUpdate(Long.valueOf(score.getUserId()),
                EnumSet.allOf(MissionType.class));
        evaluateAllForUser(score, mission -> mission.getTemplate().getType() != MissionType.AP_GAIN_OVERALL
                && wasAssignedBy(mission, score.getTimeSet()));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onScorePausesKnown(ScorePausesKnownEvent event) {
        Instant playedAt = event.score().getTimeSet();
        if (playedAt == null) {
            return;
        }
        evaluateAllForUser(event.score(), mission -> mission.getTemplate().getType() == MissionType.NO_PAUSE_N
                && wasAssignedBy(mission, playedAt));
    }

    private static boolean wasAssignedBy(UserMission mission, Instant playedAt) {
        return !playedAt.isBefore(mission.getAssignedAt());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onCampaignCompleted(CampaignCompletedEvent event) {
        creditAll(event.userId(), MissionTrigger.CAMPAIGN,
                event.completedAt() != null ? event.completedAt() : Instant.now(),
                mission -> evalCampaignComplete(mission, event));
    }

    @Transactional
    public void creditAll(Long userId, MissionTrigger trigger, Instant at, ToDoubleFunction<UserMission> contribution) {
        if (!missionsEnabled) {
            return;
        }
        for (UserMission mission : openMissionsFor(userId, trigger)) {
            if (mission.getStatus() == MissionStatus.active
                    && bankPersonal(mission, contribution.applyAsDouble(mission))) {
                completeMission(mission, userId, at);
            }
        }
        for (UserMission mission : sharedMissionsFor(userId, trigger)) {
            contribute(mission, userId, contribution.applyAsDouble(mission));
        }
    }

    private List<UserMission> openMissionsFor(Long userId, MissionTrigger trigger) {
        Instant now = Instant.now();
        return userMissionRepository.findAllActiveByUser(userId).stream()
                .filter(m -> m.getStatus() == MissionStatus.active)
                .filter(m -> m.getExpiresAt() == null || !m.getExpiresAt().isBefore(now))
                .filter(m -> m.getTemplate().getType().getTrigger() == trigger)
                .toList();
    }

    private List<UserMission> sharedMissionsFor(Long userId, MissionTrigger trigger) {
        Instant now = Instant.now();
        List<UserMission> open = userMissionRepository.findActiveSharedFor(userId).stream()
                .filter(m -> m.getExpiresAt() == null || !m.getExpiresAt().isBefore(now))
                .filter(m -> m.getTemplate().getType().getTrigger() == trigger)
                .toList();
        if (open.stream().noneMatch(m -> m.getTemplate().isEventTied())) {
            return open;
        }
        Set<UUID> begunEventIds = Set.copyOf(eventProfileRepository.findEventIdsByUser(userId));
        return open.stream()
                .filter(m -> !m.getTemplate().isEventTied()
                        || begunEventIds.contains(m.getTemplate().getEvent().getId()))
                .toList();
    }

    private void evaluateAllForUser(ScoreResponse latestScore, Predicate<UserMission> eligible) {
        Long userId = Long.valueOf(latestScore.getUserId());
        MissionScoreEvaluator.Context ctx = new MissionScoreEvaluator.Context(userId);
        creditAll(userId, MissionTrigger.SCORE,
                latestScore.getTimeSet() != null ? latestScore.getTimeSet() : Instant.now(),
                mission -> eligible.test(mission) && isCreditable(mission, latestScore)
                        ? scoreEvaluator.evaluate(mission, latestScore, ctx) : 0);
    }

    private boolean bankPersonal(UserMission mission, double contribution) {
        if (contribution <= 0) {
            return false;
        }
        return switch (mission.getTemplate().getType().getAxis()) {
            case BINARY -> true;
            case AP -> {
                mission.setProgressAp(mission.getProgressAp() + contribution);
                yield mission.getTargetAp() != null && mission.getProgressAp() >= mission.getTargetAp();
            }
            case XP -> {
                mission.setProgressCount(mission.getProgressCount() + (int) contribution);
                yield mission.getTargetXp() != null && mission.getProgressCount() >= mission.getTargetXp();
            }
            case COUNT, SECONDS -> {
                mission.setProgressCount(mission.getProgressCount() + (int) contribution);
                yield mission.getTargetCount() != null && mission.getProgressCount() >= mission.getTargetCount();
            }
        };
    }

    private void contribute(UserMission mission, Long userId, double contribution) {
        if (contribution <= 0) {
            return;
        }
        Instant now = Instant.now();
        double accepted = contributionRepository.acceptContribution(
                mission.getId(), userId, contribution, contributionCap(mission), now);
        if (accepted <= 0) {
            return;
        }
        boolean banksAp = mission.getTemplate().getType().getAxis() == MissionProgressAxis.AP;
        userMissionRepository.bankSharedProgress(mission.getId(),
                banksAp ? 0 : (int) accepted, banksAp ? accepted : 0.0);
        completeSharedIfReached(mission, now);
        if (mission.getTemplate().isMapOfTheDay()) {
            creditClanTurnout(mission, userId, now);
        }
    }

    private void creditClanTurnout(UserMission mapOfTheDay, Long userId, Instant now) {
        for (UserMission turnout : sharedMissionsFor(userId, MissionTrigger.MAP_OF_THE_DAY)) {
            contributionRepository.acceptContribution(turnout.getId(), userId, 1, null, now);
            userMissionRepository.raiseToClanTurnout(turnout.getId(), mapOfTheDay.getId());
            completeSharedIfReached(turnout, now);
        }
    }

    private void completeSharedIfReached(UserMission mission, Instant now) {
        if (userMissionRepository.claimSharedCompletion(mission.getId(), now) == 1) {
            if (mission.getPool() == MissionPool.clan) {
                clanMissionService.bankCompletion(mission);
            }
            eventPublisher.publishEvent(new SharedMissionCompletedEvent(mission.getId()));
        }
    }

    private Double contributionCap(UserMission mission) {
        if (mission.getTemplate().getType().getAxis() == MissionProgressAxis.BINARY) {
            return 1.0;
        }
        EventMissionTargets targets = mission.getTemplate().getEventTargets();
        Integer maxPerUser = targets != null ? targets.maxPerUser() : null;
        return maxPerUser != null ? maxPerUser.doubleValue() : null;
    }

    private boolean isCreditable(UserMission mission, ScoreResponse score) {
        EventMissionTargets targets = mission.getTemplate().getEventTargets();
        if (targets == null) {
            return true;
        }
        if (Boolean.TRUE.equals(targets.requirePb()) && !score.isActive()) {
            return false;
        }
        if (!Boolean.TRUE.equals(targets.requirePass())) {
            return true;
        }
        return !score.isPartial() && !modifierCacheService.containsNoFail(score.getModifierIds());
    }

    private double evalCampaignComplete(UserMission mission, CampaignCompletedEvent event) {
        if (Boolean.TRUE.equals(mission.getTargetCuratedOnly())
                && event.campaignStatus() != CampaignStatus.CURATED) {
            return 0;
        }
        return 1;
    }

    @Transactional
    public void settleReached(UUID missionId) {
        UserMission mission = userMissionRepository.findById(missionId)
                .orElseThrow(() -> new ResourceNotFoundException("UserMission", missionId));
        Instant earnedAt = mission.getCompletedAt() != null ? mission.getCompletedAt() : Instant.now();
        completeMission(mission, mission.getUser().getId(), earnedAt);
    }

    private void completeMission(UserMission mission, Long userId, Instant completedAt) {
        if (userMissionRepository.claimCompletion(mission.getId(), completedAt) == 0) {
            return;
        }
        mission.setStatus(MissionStatus.completed);
        mission.setCompletedAt(completedAt);

        if (mission.getXpReward() > 0) {
            int xpReward = mission.getXpReward();
            levelUpAwardService.addMissionXp(userId, mission.getTemplate(), (double) (xpReward));
            creditXpToWindowMissions(userId, xpReward, completedAt, mission.getPool() != MissionPool.clan);
        }
        if (mission.getItemReward() != null && !mission.isItemAwarded()) {
            try {
                itemAwardService.awardSystem(userId, mission.getItemReward().getId(),
                        ItemSource.mission, mission.getId().toString(),
                        "Mission reward: " + mission.getTemplate().getName());
                mission.setItemAwarded(true);
            } catch (Exception e) {
                log.warn("Failed to award crate for mission {}: {}", mission.getId(), e.getMessage());
            }
        }

        if (mission.getPool() == MissionPool.event) {
            int bonusXp = eventMissionService.onEventMissionCompleted(mission, userId);
            if (bonusXp > 0) {
                creditXpToWindowMissions(userId, bonusXp, completedAt, true);
            }
        }

        publishCompletionEvent(userId, mission);
        contributeToParent(mission, userId, completedAt);
        if (mission.getPool() == MissionPool.daily || mission.getPool() == MissionPool.weekly) {
            creditAll(userId, MissionTrigger.MISSION, completedAt, cleared -> 1);
        }
    }

    private void contributeToParent(UserMission mission, Long userId, Instant completedAt) {
        UserMission parent = mission.getParentMission();
        if (parent != null && parent.getStatus() == MissionStatus.active && parent.getExpiresAt().isAfter(completedAt)) {
            contribute(parent, userId, 1);
        }
    }

    @Transactional
    public void creditXp(Long userId, Double amount) {
        creditXpFrom(userId, amount, true);
    }

    @Transactional
    public void creditMissionXp(Long userId, MissionTemplate template, Double amount) {
        creditXpFrom(userId, amount, template.getPool() != MissionPool.clan);
    }

    private void creditXpFrom(Long userId, Double amount, boolean feedsClan) {
        if (!missionsEnabled)
            return;
        if (amount == null)
            return;
        int gained = (int) (Rounding.round(amount, 0));
        creditXpToWindowMissions(userId, gained, Instant.now(), feedsClan);
    }

    private void creditXpToWindowMissions(Long userId, int xpAmount, Instant completedAt, boolean feedsClan) {
        if (xpAmount <= 0)
            return;
        for (UserMission window : openMissionsFor(userId, MissionTrigger.SCORE)) {
            if (window.getTemplate().getType() != MissionType.XP_IN_WINDOW)
                continue;
            if (bankPersonal(window, xpAmount)) {
                completeMission(window, userId, completedAt);
            }
        }
        for (UserMission window : sharedMissionsFor(userId, MissionTrigger.SCORE)) {
            if (window.getTemplate().getType() != MissionType.XP_IN_WINDOW
                    || (!feedsClan && window.getPool() == MissionPool.clan))
                continue;
            contribute(window, userId, xpAmount);
        }
    }

    private void publishCompletionEvent(Long userId, UserMission mission) {
        User user = userRepository.findById(userId).orElse(null);
        if (user == null)
            return;

        MissionCompletedResponse payload = MissionCompletedResponse.builder()
                .userId(userId)
                .userName(user.getName())
                .userCountry(user.getCountry())
                .userAvatarUrl(user.getAvatarUrl())
                .userCdnAvatarUrl(user.getCdnAvatarUrl())
                .userClan(ClanRefCache.forUser(userId))
                .completedAt(mission.getCompletedAt())
                .missionId(mission.getId())
                .templateId(mission.getTemplate() != null ? mission.getTemplate().getId() : null)
                .templateCode(mission.getTemplate() != null ? mission.getTemplate().getCode() : null)
                .templateName(mission.getTemplate() != null ? mission.getTemplate().getName() : null)
                .templateDescription(mission.getTemplate() != null
                        ? MissionMapper.renderDescription(mission) : null)
                .type(mission.getTemplate() != null && mission.getTemplate().getType() != null
                        ? mission.getTemplate().getType().name() : null)
                .pool(mission.getPool() != null ? mission.getPool().name() : null)
                .band(mission.getBand() != null ? mission.getBand().name() : null)
                .categoryId(mission.getCategory() != null ? mission.getCategory().getId() : null)
                .categoryCode(mission.getCategory() != null ? mission.getCategory().getCode() : null)
                .targetMapDifficultyId(mission.getTargetMapDifficulty() != null
                        ? mission.getTargetMapDifficulty().getId() : null)
                .xpAwarded(mission.getXpReward() != null ? (double) (mission.getXpReward()) : null)
                .itemAwardedId(mission.isItemAwarded() && mission.getItemReward() != null
                        ? mission.getItemReward().getId() : null)
                .build();

        eventPublisher.publishEvent(new MissionCompletedEvent(payload));
    }

}
