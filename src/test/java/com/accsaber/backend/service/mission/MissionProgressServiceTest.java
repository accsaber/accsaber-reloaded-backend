package com.accsaber.backend.service.mission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import com.accsaber.backend.model.dto.EventMissionTargets;
import com.accsaber.backend.model.dto.response.score.ScoreResponse;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.campaign.CampaignStatus;
import com.accsaber.backend.model.entity.clan.Clan;
import com.accsaber.backend.model.entity.map.Batch;
import com.accsaber.backend.model.entity.map.BatchStatus;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.mission.Event;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionStatus;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.score.Score;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.model.entity.user.UserRelationType;
import com.accsaber.backend.model.event.CampaignCompletedEvent;
import com.accsaber.backend.model.event.ScoreImportedEvent;
import com.accsaber.backend.model.event.ScorePausesKnownEvent;
import com.accsaber.backend.model.event.SharedMissionCompletedEvent;
import com.accsaber.backend.model.event.ScoreSubmittedEvent;
import com.accsaber.backend.repository.map.BatchRepository;
import com.accsaber.backend.repository.map.MapDifficultyRepository;
import com.accsaber.backend.repository.mission.MissionContributionRepository;
import com.accsaber.backend.repository.mission.UserEventProfileRepository;
import com.accsaber.backend.repository.mission.UserMissionRepository;
import com.accsaber.backend.repository.score.ScoreRepository;
import com.accsaber.backend.repository.user.UserCategoryStatisticsRepository;
import com.accsaber.backend.repository.user.UserRelationRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.service.clan.ClanMissionService;
import com.accsaber.backend.service.infra.ModifierCacheService;
import com.accsaber.backend.service.item.ItemAwardService;
import com.accsaber.backend.service.item.LevelUpAwardService;

@ExtendWith(MockitoExtension.class)
class MissionProgressServiceTest {

        private static final Long USER_ID = 76561198000000001L;
        private static final String OVERALL = "overall";

        @Mock
        private UserMissionRepository userMissionRepository;
        @Mock
        private MissionContributionRepository contributionRepository;
        @Mock
        private UserEventProfileRepository eventProfileRepository;
        @Mock
        private ScoreRepository scoreRepository;
        @Mock
        private LevelUpAwardService levelUpAwardService;
        @Mock
        private ItemAwardService itemAwardService;
        @Mock
        private UserRepository userRepository;
        @Mock
        private ApplicationEventPublisher eventPublisher;
        @Mock
        private EventMissionService eventMissionService;
        @Mock
        private UserCategoryStatisticsRepository statisticsRepository;
        @Mock
        private BatchRepository batchRepository;
        @Mock
        private MapDifficultyRepository mapDifficultyRepository;
        @Mock
        private UserRelationRepository userRelationRepository;
        @Mock
        private ModifierCacheService modifierCacheService;
        @Mock
        private ClanMissionService clanMissionService;

        private MissionProgressService service;

        private UUID mapDifficultyId;

        @BeforeEach
        void setUp() {
                service = new MissionProgressService(userMissionRepository, contributionRepository,
                                eventProfileRepository, levelUpAwardService, itemAwardService, userRepository,
                                eventPublisher, eventMissionService, modifierCacheService, clanMissionService,
                                new MissionScoreEvaluator(scoreRepository, statisticsRepository, batchRepository,
                                                mapDifficultyRepository, userRelationRepository));
                ReflectionTestUtils.setField(service, "missionsEnabled", true);
                mapDifficultyId = UUID.randomUUID();
                lenient().when(userRepository.findById(anyLong())).thenReturn(Optional.empty());
                lenient().when(userMissionRepository.claimCompletion(any(), any())).thenReturn(1);
        }

        private UserMission mission(MissionType type) {
                return UserMission.builder()
                                .id(UUID.randomUUID())
                                .template(MissionTemplate.builder().type(type).name(type.name()).build())
                                .pool(MissionPool.event)
                                .status(MissionStatus.active)
                                .progressCount(0)
                                .progressAp(0.0)
                                .xpReward(0)
                                .build();
        }

        private ScoreResponse score(boolean active) {
                return ScoreResponse.builder()
                                .id(UUID.randomUUID())
                                .userId(String.valueOf(USER_ID))
                                .mapDifficultyId(mapDifficultyId)
                                .categoryId(UUID.randomUUID())
                                .score(1_000_000)
                                .active(active)
                                .timeSet(Instant.now())
                                .build();
        }

        private void givenMissions(UserMission... missions) {
                when(userMissionRepository.findAllActiveByUser(USER_ID)).thenReturn(List.of(missions));
        }

        @Nested
        class ApGainOverall {

                @Test
                void accumulatesGainAndCompletesAtTarget() {
                        UserMission m = mission(MissionType.AP_GAIN_OVERALL);
                        m.setTargetAp(5.0);
                        givenMissions(m);
                        when(statisticsRepository.findActiveApGainOverPrevious(USER_ID, OVERALL))
                                        .thenReturn(Optional.of(3.5));

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(m.getProgressAp()).isEqualByComparingTo(3.5);
                        assertThat(m.getStatus()).isEqualTo(MissionStatus.active);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(m.getProgressAp()).isEqualByComparingTo(7.0);
                        assertThat(m.getStatus()).isEqualTo(MissionStatus.completed);
                }

                @Test
                void ignoresInactiveScoreSoStaleGainIsNotRecounted() {
                        UserMission m = mission(MissionType.AP_GAIN_OVERALL);
                        m.setTargetAp(5.0);
                        givenMissions(m);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(false)));

                        assertThat(m.getProgressAp()).isEqualByComparingTo(0.0);
                        verify(statisticsRepository, never()).findActiveApGainOverPrevious(anyLong(), anyString());
                }

                @Test
                void ignoresNonPositiveGain() {
                        UserMission m = mission(MissionType.AP_GAIN_OVERALL);
                        m.setTargetAp(5.0);
                        givenMissions(m);
                        when(statisticsRepository.findActiveApGainOverPrevious(USER_ID, OVERALL))
                                        .thenReturn(Optional.of(0.0));

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(m.getProgressAp()).isEqualByComparingTo(0.0);
                        assertThat(m.getStatus()).isEqualTo(MissionStatus.active);
                }
        }

        @Nested
        class CampaignComplete {

                private CampaignCompletedEvent event(CampaignStatus status) {
                        return new CampaignCompletedEvent(USER_ID, UUID.randomUUID(), status, Instant.now());
                }

                @ParameterizedTest(name = "{0}")
                @CsvSource({
                                "curated only ignores non-curated campaign, true, PUBLISHED, 0, active",
                                "curated only counts curated campaign, true, CURATED, 1, completed",
                                "without curated only counts any campaign, false, PUBLISHED, 1, completed"
                })
                void countsCampaignCompletionsByCuration(String description, boolean curatedOnly,
                                CampaignStatus campaignStatus, int expectedProgress, MissionStatus expectedStatus) {
                        UserMission m = mission(MissionType.CAMPAIGN_COMPLETE_N);
                        m.setTargetCount(1);
                        if (curatedOnly) {
                                m.setTargetCuratedOnly(true);
                        }
                        givenMissions(m);

                        service.onCampaignCompleted(event(campaignStatus));

                        assertThat(m.getProgressCount()).isEqualTo(expectedProgress);
                        assertThat(m.getStatus()).isEqualTo(expectedStatus);
                }

                @Test
                void campaignMissionIsNotReachedByScoreEvaluation() {
                        UserMission m = mission(MissionType.CAMPAIGN_COMPLETE_N);
                        m.setTargetCount(1);
                        givenMissions(m);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(m.getProgressCount()).isZero();
                }

                @Test
                void scoreMissionIsNotReachedByCampaignEvaluation() {
                        UserMission m = mission(MissionType.SCORES_N);
                        m.setTargetCount(1);
                        givenMissions(m);

                        service.onCampaignCompleted(event(CampaignStatus.CURATED));

                        assertThat(m.getProgressCount()).isZero();
                }
        }

        @Nested
        class SnipeRivalAnyMap {

                @Test
                void noRivalsMeansNoProgress() {
                        UserMission m = mission(MissionType.SNIPE_RIVAL_ANY_MAP);
                        m.setTargetCount(1);
                        givenMissions(m);
                        when(userRelationRepository.findActiveTargetUserIdsByTypes(USER_ID,
                                        List.of(UserRelationType.rival))).thenReturn(List.of());

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(m.getProgressCount()).isZero();
                        verify(scoreRepository, never()).existsRivalScoreBelow(any(), any(), any());
                }

                @Test
                void beatingARivalProgresses() {
                        UserMission m = mission(MissionType.SNIPE_RIVAL_ANY_MAP);
                        m.setTargetCount(1);
                        givenMissions(m);
                        when(userRelationRepository.findActiveTargetUserIdsByTypes(USER_ID,
                                        List.of(UserRelationType.rival))).thenReturn(List.of(2L));
                        when(scoreRepository.existsRivalScoreBelow(eq(mapDifficultyId), eq(List.of(2L)),
                                        eq(1_000_000))).thenReturn(true);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(m.getProgressCount()).isEqualTo(1);
                        assertThat(m.getStatus()).isEqualTo(MissionStatus.completed);
                }

                @Test
                void notBeatingAnyRivalDoesNotProgress() {
                        UserMission m = mission(MissionType.SNIPE_RIVAL_ANY_MAP);
                        m.setTargetCount(1);
                        givenMissions(m);
                        when(userRelationRepository.findActiveTargetUserIdsByTypes(USER_ID,
                                        List.of(UserRelationType.rival))).thenReturn(List.of(2L));
                        when(scoreRepository.existsRivalScoreBelow(any(), any(), any())).thenReturn(false);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(m.getProgressCount()).isZero();
                }

                @Test
                void rivalsAreResolvedOncePerScoreAcrossMissions() {
                        UserMission a = mission(MissionType.SNIPE_RIVAL_ANY_MAP);
                        a.setTargetCount(5);
                        UserMission b = mission(MissionType.SNIPE_RIVAL_ANY_MAP);
                        b.setTargetCount(5);
                        givenMissions(a, b);
                        when(userRelationRepository.findActiveTargetUserIdsByTypes(USER_ID,
                                        List.of(UserRelationType.rival))).thenReturn(List.of(2L));
                        when(scoreRepository.existsRivalScoreBelow(any(), any(), any())).thenReturn(true);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        verify(userRelationRepository, org.mockito.Mockito.times(1))
                                        .findActiveTargetUserIdsByTypes(anyLong(), any());
                        assertThat(a.getProgressCount()).isEqualTo(1);
                        assertThat(b.getProgressCount()).isEqualTo(1);
                }
        }

        @Nested
        class BatchPlayN {

                private Batch releasedBatch(UUID id) {
                        return Batch.builder().id(id).status(BatchStatus.RELEASED).build();
                }

                @Test
                void countsMapsInLatestReleasedBatch() {
                        UUID batchId = UUID.randomUUID();
                        UserMission m = mission(MissionType.BATCH_PLAY_N);
                        m.setTargetCount(1);
                        givenMissions(m);
                        when(batchRepository.findFirstByStatusOrderByReleasedAtDesc(BatchStatus.RELEASED))
                                        .thenReturn(Optional.of(releasedBatch(batchId)));
                        when(mapDifficultyRepository.existsByIdAndBatch_Id(mapDifficultyId, batchId))
                                        .thenReturn(true);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(m.getProgressCount()).isEqualTo(1);
                        assertThat(m.getStatus()).isEqualTo(MissionStatus.completed);
                }

                @Test
                void ignoresMapsOutsideLatestBatch() {
                        UUID batchId = UUID.randomUUID();
                        UserMission m = mission(MissionType.BATCH_PLAY_N);
                        m.setTargetCount(1);
                        givenMissions(m);
                        when(batchRepository.findFirstByStatusOrderByReleasedAtDesc(BatchStatus.RELEASED))
                                        .thenReturn(Optional.of(releasedBatch(batchId)));
                        when(mapDifficultyRepository.existsByIdAndBatch_Id(mapDifficultyId, batchId))
                                        .thenReturn(false);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(m.getProgressCount()).isZero();
                }

                @Test
                void countsPartialAttemptsLikePlayNMaps() {
                        UUID batchId = UUID.randomUUID();
                        UserMission m = mission(MissionType.BATCH_PLAY_N);
                        m.setTargetCount(2);
                        givenMissions(m);
                        when(batchRepository.findFirstByStatusOrderByReleasedAtDesc(BatchStatus.RELEASED))
                                        .thenReturn(Optional.of(releasedBatch(batchId)));
                        when(mapDifficultyRepository.existsByIdAndBatch_Id(mapDifficultyId, batchId))
                                        .thenReturn(true);

                        ScoreResponse partial = score(false).toBuilder().partial(true).build();
                        service.onScoreSubmitted(new ScoreSubmittedEvent(partial));

                        assertThat(m.getProgressCount()).isEqualTo(1);
                }

                @Test
                void requirePbOnlyCountsPersonalBests() {
                        UUID batchId = UUID.randomUUID();
                        UserMission m = mission(MissionType.BATCH_PLAY_N);
                        m.getTemplate().setEventTargets(EventMissionTargets.builder().count(2).requirePb(true).build());
                        m.setTargetCount(2);
                        givenMissions(m);
                        when(batchRepository.findFirstByStatusOrderByReleasedAtDesc(BatchStatus.RELEASED))
                                        .thenReturn(Optional.of(releasedBatch(batchId)));
                        when(mapDifficultyRepository.existsByIdAndBatch_Id(mapDifficultyId, batchId))
                                        .thenReturn(true);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(false)));
                        assertThat(m.getProgressCount()).isZero();

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));
                        assertThat(m.getProgressCount()).isEqualTo(1);
                }

                @Test
                void latestBatchIsResolvedOncePerScoreAcrossMissions() {
                        UUID batchId = UUID.randomUUID();
                        UserMission a = mission(MissionType.BATCH_PLAY_N);
                        a.setTargetCount(5);
                        UserMission b = mission(MissionType.BATCH_PLAY_N);
                        b.setTargetCount(5);
                        givenMissions(a, b);
                        when(batchRepository.findFirstByStatusOrderByReleasedAtDesc(BatchStatus.RELEASED))
                                        .thenReturn(Optional.of(releasedBatch(batchId)));
                        when(mapDifficultyRepository.existsByIdAndBatch_Id(mapDifficultyId, batchId))
                                        .thenReturn(true);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        verify(batchRepository, times(1)).findFirstByStatusOrderByReleasedAtDesc(any());
                        assertThat(a.getProgressCount()).isEqualTo(1);
                        assertThat(b.getProgressCount()).isEqualTo(1);
                }

                @Test
                void noReleasedBatchMeansNoProgress() {
                        UserMission m = mission(MissionType.BATCH_PLAY_N);
                        m.setTargetCount(1);
                        givenMissions(m);
                        when(batchRepository.findFirstByStatusOrderByReleasedAtDesc(BatchStatus.RELEASED))
                                        .thenReturn(Optional.empty());

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(m.getProgressCount()).isZero();
                }
        }

        @Nested
        class PbRankedBefore {

                @Test
                void countsMapsRankedBeforeTheCutoff() {
                        Instant cutoff = Instant.parse("2023-01-01T00:00:00Z");
                        UserMission m = mission(MissionType.PB_RANKED_BEFORE_N);
                        m.setTargetCount(1);
                        m.setTargetRankedBefore(cutoff);
                        givenMissions(m);
                        when(mapDifficultyRepository.existsByIdAndRankedAtGreaterThanEqualAndRankedAtBefore(
                                        mapDifficultyId, Instant.EPOCH, cutoff))
                                        .thenReturn(true);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(m.getProgressCount()).isEqualTo(1);
                        assertThat(m.getStatus()).isEqualTo(MissionStatus.completed);
                }

                @Test
                void ignoresMapsRankedAfterTheCutoff() {
                        Instant cutoff = Instant.parse("2023-01-01T00:00:00Z");
                        UserMission m = mission(MissionType.PB_RANKED_BEFORE_N);
                        m.setTargetCount(1);
                        m.setTargetRankedBefore(cutoff);
                        givenMissions(m);
                        when(mapDifficultyRepository.existsByIdAndRankedAtGreaterThanEqualAndRankedAtBefore(
                                        mapDifficultyId, Instant.EPOCH, cutoff))
                                        .thenReturn(false);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(m.getProgressCount()).isZero();
                }

                @Test
                void ignoresInactiveScore() {
                        UserMission m = mission(MissionType.PB_RANKED_BEFORE_N);
                        m.setTargetCount(1);
                        m.setTargetRankedBefore(Instant.parse("2023-01-01T00:00:00Z"));
                        givenMissions(m);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(false)));

                        assertThat(m.getProgressCount()).isZero();
                        verify(mapDifficultyRepository, never())
                                        .existsByIdAndRankedAtGreaterThanEqualAndRankedAtBefore(any(), any(), any());
                }

                @Test
                void rankedAfterNarrowsTheWindow() {
                        Instant from = Instant.parse("2026-01-01T00:00:00Z");
                        Instant until = Instant.parse("2027-01-01T00:00:00Z");
                        UserMission m = mission(MissionType.PB_RANKED_BEFORE_N);
                        m.getTemplate().setEventTargets(EventMissionTargets.builder().count(1).rankedBefore(until).rankedAfter(from).build());
                        m.setTargetCount(1);
                        m.setTargetRankedBefore(until);
                        givenMissions(m);
                        when(mapDifficultyRepository.existsByIdAndRankedAtGreaterThanEqualAndRankedAtBefore(
                                        mapDifficultyId, from, until)).thenReturn(true);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(m.getProgressCount()).isEqualTo(1);
                }
        }

        @Nested
        class StreakSum {

                @Test
                void sumsEveryAttemptIncludingPartials() {
                        UserMission m = mission(MissionType.STREAK_SUM_N);
                        m.setTargetCount(100);
                        givenMissions(m);

                        ScoreResponse partial = score(false).toBuilder().streak115(60).partial(true).build();
                        service.onScoreSubmitted(new ScoreSubmittedEvent(partial));
                        assertThat(m.getProgressCount()).isEqualTo(60);

                        ScoreResponse full = score(true).toBuilder().streak115(40).build();
                        service.onScoreSubmitted(new ScoreSubmittedEvent(full));
                        assertThat(m.getProgressCount()).isEqualTo(100);
                        assertThat(m.getStatus()).isEqualTo(MissionStatus.completed);
                }

                @Test
                void ignoresScoresWithNoStreak() {
                        UserMission m = mission(MissionType.STREAK_SUM_N);
                        m.setTargetCount(100);
                        givenMissions(m);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(m.getProgressCount()).isZero();
                }
        }

        @Nested
        class NoDoubleCompletion {

                @Test
                void missionCompletedByXpCreditIsNotCompletedAgainByTheOuterLoop() {
                        UserMission rewarding = mission(MissionType.SCORES_N);
                        rewarding.setTargetCount(1);
                        rewarding.setXpReward(200);
                        UserMission window = mission(MissionType.XP_IN_WINDOW);
                        window.setTargetXp(100);
                        window.setXpReward(100);
                        givenMissions(rewarding, window);

                        ScoreResponse scored = score(true).toBuilder().xpGained(50.0).build();
                        service.onScoreSubmitted(new ScoreSubmittedEvent(scored));

                        assertThat(rewarding.getStatus()).isEqualTo(MissionStatus.completed);
                        assertThat(window.getStatus()).isEqualTo(MissionStatus.completed);
                        verify(levelUpAwardService, times(1))
                                        .addMissionXp(eq(USER_ID), any(), eq((double) (100)));
                        verify(eventMissionService, times(1)).onEventMissionCompleted(eq(window), eq(USER_ID));
                }
        }

        @Nested
        class SettleReached {

                private UserMission reached() {
                        UserMission m = mission(MissionType.STREAK_SUM_N);
                        m.setUser(User.builder().id(USER_ID).build());
                        m.setTargetCount(125);
                        m.setProgressCount(140);
                        m.setXpReward(200);
                        when(userMissionRepository.findById(m.getId())).thenReturn(Optional.of(m));
                        return m;
                }

                @Test
                void paysTheMissionAndTheEventBonusAtTheEarnedTime() {
                        UserMission m = reached();
                        Instant earnedAt = Instant.parse("2026-12-20T10:00:00Z");
                        m.setCompletedAt(earnedAt);

                        service.settleReached(m.getId());

                        assertThat(m.getStatus()).isEqualTo(MissionStatus.completed);
                        assertThat(m.getCompletedAt()).isEqualTo(earnedAt);
                        verify(levelUpAwardService).addMissionXp(USER_ID, m.getTemplate(), 200.0);
                        verify(eventMissionService).onEventMissionCompleted(m, USER_ID);
                }

                @Test
                void paysNothingWhenAScoreCompletedItFirst() {
                        UserMission m = reached();
                        when(userMissionRepository.claimCompletion(any(), any())).thenReturn(0);

                        service.settleReached(m.getId());

                        verify(levelUpAwardService, never()).addMissionXp(any(), any(), any());
                        verify(eventMissionService, never()).onEventMissionCompleted(any(), any());
                }
        }

        @Nested
        class Gating {

                @Test
                void expiredMissionIsNotEvaluated() {
                        UserMission m = mission(MissionType.SCORES_N);
                        m.setTargetCount(1);
                        m.setExpiresAt(Instant.now().minusSeconds(60));
                        givenMissions(m);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(m.getProgressCount()).isZero();
                }

                @Test
                void disabledMissionsShortCircuit() {
                        ReflectionTestUtils.setField(service, "missionsEnabled", false);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));
                        service.onCampaignCompleted(new CampaignCompletedEvent(USER_ID, UUID.randomUUID(),
                                        CampaignStatus.CURATED, Instant.now()));

                        verify(userMissionRepository, never()).findAllActiveByUser(anyLong());
                }
        }

        @Nested
        class RequirePass {

                private UserMission passOnly(MissionType type) {
                        UserMission m = mission(type);
                        m.getTemplate().setEventTargets(EventMissionTargets.builder().count(20).requirePass(true).build());
                        m.setTargetCount(20);
                        return m;
                }

                @Test
                void partialAttemptEarnsNoCredit() {
                        UserMission m = passOnly(MissionType.PLAY_N_MAPS);
                        givenMissions(m);

                        ScoreResponse partial = score(false).toBuilder().partial(true).build();
                        service.onScoreSubmitted(new ScoreSubmittedEvent(partial));

                        assertThat(m.getProgressCount()).isZero();
                }

                @Test
                void noFailScoreEarnsNoCredit() {
                        UUID noFailId = UUID.randomUUID();
                        UserMission m = passOnly(MissionType.PLAY_N_MAPS);
                        givenMissions(m);
                        when(modifierCacheService.containsNoFail(List.of(noFailId))).thenReturn(true);

                        ScoreResponse nf = score(true).toBuilder().modifierIds(List.of(noFailId)).build();
                        service.onScoreSubmitted(new ScoreSubmittedEvent(nf));

                        assertThat(m.getProgressCount()).isZero();
                }

                @Test
                void completedPassEarnsCredit() {
                        UserMission m = passOnly(MissionType.PLAY_N_MAPS);
                        givenMissions(m);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(m.getProgressCount()).isEqualTo(1);
                }

                @Test
                void worseButCompletedScoreStillEarnsCredit() {
                        UserMission m = passOnly(MissionType.PLAY_N_MAPS);
                        givenMissions(m);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(false)));

                        assertThat(m.getProgressCount()).isEqualTo(1);
                }

                @Test
                void templateWithoutTheFlagStillCountsPartials() {
                        UserMission m = mission(MissionType.PLAY_N_MAPS);
                        m.setTargetCount(20);
                        givenMissions(m);

                        ScoreResponse partial = score(false).toBuilder().partial(true).build();
                        service.onScoreSubmitted(new ScoreSubmittedEvent(partial));

                        assertThat(m.getProgressCount()).isEqualTo(1);
                        verify(modifierCacheService, never()).containsNoFail(any());
                }
        }

        @Nested
        class CategoryScope {

                @Test
                void categoryScopedMissionIgnoresOtherCategories() {
                        UserMission m = mission(MissionType.BATCH_PLAY_N);
                        m.setTargetCount(1);
                        m.setCategory(Category.builder().id(UUID.randomUUID()).code("tech_acc").build());
                        givenMissions(m);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(m.getProgressCount()).isZero();
                        verify(batchRepository, never()).findFirstByStatusOrderByReleasedAtDesc(any());
                }
        }

        @Nested
        class Community {

                private UserMission communityMission(MissionType type) {
                        UserMission m = mission(type);
                        m.setPool(MissionPool.community);
                        m.setUser(null);
                        m.getTemplate().setPool(MissionPool.community);
                        return m;
                }

                private void givenCommunity(UserMission... missions) {
                        when(userMissionRepository.findAllActiveByUser(USER_ID)).thenReturn(List.of());
                        when(userMissionRepository.findActiveSharedFor(USER_ID)).thenReturn(List.of(missions));
                }

                private void accepting(UserMission m, double amount) {
                        when(contributionRepository.acceptContribution(eq(m.getId()), eq(USER_ID), anyDouble(),
                                        any(), any())).thenReturn(amount);
                }

                @Test
                void aScoreBanksIntoTheSharedRowWithoutTouchingItInMemory() {
                        UserMission m = communityMission(MissionType.SCORES_N);
                        m.setTargetCount(500);
                        givenCommunity(m);
                        accepting(m, 1.0);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        verify(userMissionRepository).bankSharedProgress(m.getId(), 1, 0.0);
                        assertThat(m.getProgressCount()).isZero();
                }

                @Test
                void streakSumContributesTheWholeStreakNotOne() {
                        UserMission m = communityMission(MissionType.STREAK_SUM_N);
                        m.setTargetCount(100000);
                        givenCommunity(m);
                        accepting(m, 42.0);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(
                                        score(true).toBuilder().streak115(42).build()));

                        verify(contributionRepository).acceptContribution(eq(m.getId()), eq(USER_ID), eq(42.0),
                                        isNull(), any());
                        verify(userMissionRepository).bankSharedProgress(m.getId(), 42, 0.0);
                }

                @Test
                void apMissionsBankIntoTheApColumn() {
                        UserMission m = communityMission(MissionType.AP_GAIN_OVERALL);
                        m.setTargetAp(10000.0);
                        givenCommunity(m);
                        when(statisticsRepository.findActiveApGainOverPrevious(USER_ID, OVERALL))
                                        .thenReturn(Optional.of(3.5));
                        accepting(m, 3.5);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        verify(userMissionRepository).bankSharedProgress(m.getId(), 0, 3.5);
                        assertThat(m.getProgressAp()).isEqualByComparingTo(0.0);
                }

                @Test
                void whoeverCrossesTheTargetPublishesTheCompletionOnce() {
                        UserMission m = communityMission(MissionType.SCORES_N);
                        m.setTargetCount(1);
                        givenCommunity(m);
                        accepting(m, 1.0);
                        when(userMissionRepository.claimSharedCompletion(eq(m.getId()), any())).thenReturn(1);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        verify(eventPublisher).publishEvent(new SharedMissionCompletedEvent(m.getId()));
                }

                @Test
                void losingTheCompletionRacePublishesNothing() {
                        UserMission m = communityMission(MissionType.SCORES_N);
                        m.setTargetCount(1);
                        givenCommunity(m);
                        accepting(m, 1.0);
                        when(userMissionRepository.claimSharedCompletion(eq(m.getId()), any())).thenReturn(0);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        verify(eventPublisher, never()).publishEvent(any(SharedMissionCompletedEvent.class));
                }

                @Test
                void aPlayerAtTheirCapAddsNothingToTheBar() {
                        UserMission m = communityMission(MissionType.SCORES_N);
                        m.setTargetCount(500);
                        givenCommunity(m);
                        accepting(m, 0.0);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        verify(userMissionRepository, never()).bankSharedProgress(any(), anyInt(), anyDouble());
                        verify(userMissionRepository, never()).claimSharedCompletion(any(), any());
                }

                @Test
                void maxPerUserIsPassedAsTheCap() {
                        UserMission m = communityMission(MissionType.SCORES_N);
                        m.setTargetCount(500);
                        m.getTemplate().setEventTargets(EventMissionTargets.builder().count(500).maxPerUser(5).build());
                        givenCommunity(m);
                        accepting(m, 1.0);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        verify(contributionRepository).acceptContribution(eq(m.getId()), eq(USER_ID), eq(1.0),
                                        eq(5.0), any());
                }

                @Test
                void binaryMissionsCountEachPlayerOnceHoweverOftenTheyReplay() {
                        UserMission m = communityMission(MissionType.PB_SPECIFIC_MAP);
                        m.setTargetCount(500);
                        m.setTargetMapDifficulty(MapDifficulty.builder().id(mapDifficultyId).build());
                        givenCommunity(m);
                        accepting(m, 1.0);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        verify(contributionRepository).acceptContribution(eq(m.getId()), eq(USER_ID), eq(1.0),
                                        eq(1.0), any());
                }

                @Test
                void anEventScopedOneIgnoresPlayersWhoNeverJoined() {
                        UserMission m = communityMission(MissionType.SCORES_N);
                        m.setTargetCount(500);
                        m.getTemplate().setEvent(Event.builder().id(UUID.randomUUID()).build());
                        givenCommunity(m);
                        when(eventProfileRepository.findEventIdsByUser(USER_ID)).thenReturn(List.of());

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        verify(contributionRepository, never()).acceptContribution(any(), anyLong(), anyDouble(),
                                        any(), any());
                }

                @Test
                void anEventScopedOneCountsPlayersWhoJoined() {
                        UserMission m = communityMission(MissionType.SCORES_N);
                        m.setTargetCount(500);
                        UUID eventId = UUID.randomUUID();
                        m.getTemplate().setEvent(Event.builder().id(eventId).build());
                        givenCommunity(m);
                        when(eventProfileRepository.findEventIdsByUser(USER_ID)).thenReturn(List.of(eventId));
                        accepting(m, 1.0);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        verify(userMissionRepository).bankSharedProgress(m.getId(), 1, 0.0);
                }

                @Test
                void anExpiredCommunityMissionTakesNothing() {
                        UserMission m = communityMission(MissionType.SCORES_N);
                        m.setTargetCount(500);
                        m.setExpiresAt(Instant.now().minusSeconds(60));
                        givenCommunity(m);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        verify(contributionRepository, never()).acceptContribution(any(), anyLong(), anyDouble(),
                                        any(), any());
                }
        }

        @Nested
        class ClanMissions {

                private final Clan clan = Clan.builder().id(UUID.randomUUID()).build();

                private UserMission clanRow(MissionType type) {
                        UserMission m = mission(type);
                        m.setPool(MissionPool.clan);
                        m.setClan(clan);
                        m.getTemplate().setPool(MissionPool.clan);
                        m.setExpiresAt(Instant.now().plusSeconds(3600));
                        return m;
                }

                @Test
                void aClanCounterThatCompletesBanksTheClanRewards() {
                        UserMission counter = clanRow(MissionType.SCORES_N);
                        counter.setUser(null);
                        counter.setTargetCount(1);
                        when(userMissionRepository.findActiveSharedFor(USER_ID)).thenReturn(List.of(counter));
                        when(contributionRepository.acceptContribution(eq(counter.getId()), eq(USER_ID), anyDouble(),
                                        any(), any())).thenReturn(1.0);
                        when(userMissionRepository.claimSharedCompletion(eq(counter.getId()), any())).thenReturn(1);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        verify(clanMissionService).bankCompletion(counter);
                        verify(eventPublisher).publishEvent(new SharedMissionCompletedEvent(counter.getId()));
                }

                private void verifyCredited(UserMission m, int credits) {
                        verify(contributionRepository, times(credits)).acceptContribution(eq(m.getId()), eq(USER_ID),
                                        eq(1.0), any(), any());
                }

                @ParameterizedTest(name = "partial {0}, played by the clan already: {1} -> {2}")
                @CsvSource({ "false, false, 1", "false, true, 0", "true, false, 0" })
                void aDifferentMapCountsOnceForTheClanWithoutAPb(boolean partial, boolean played, int credits) {
                        UserMission maps = clanRow(MissionType.DISTINCT_MAPS_N);
                        maps.getTemplate().setEventTargets(EventMissionTargets.builder().days(14).build());
                        when(userMissionRepository.findActiveSharedFor(USER_ID)).thenReturn(List.of(maps));
                        ScoreResponse play = score(false).toBuilder().partial(partial).build();
                        lenient().when(scoreRepository.hasEarlierClanScoreOnMap(play.getId(), clan.getId(),
                                        play.getTimeSet().minus(Duration.ofDays(14)))).thenReturn(played);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(play));

                        verifyCredited(maps, credits);
                }

                @ParameterizedTest(name = "PB {0} -> {1}")
                @CsvSource({ "true, 1", "false, 0" })
                void aStaleClanPbIsNotUsedUpByTheTriesBeforeIt(boolean pb, int credits) {
                        UserMission stale = clanRow(MissionType.STALE_PB_N);
                        stale.setAssignedAt(Instant.now().minusSeconds(3600));
                        stale.getTemplate().setEventTargets(EventMissionTargets.builder().days(60).requirePb(true).build());
                        when(userMissionRepository.findActiveSharedFor(USER_ID)).thenReturn(List.of(stale));
                        ScoreResponse play = score(pb).toBuilder().ap(700.0).build();
                        lenient().when(scoreRepository.hasPbOrQualifyingPlaySince(eq(USER_ID), eq(mapDifficultyId),
                                        eq(play.getId()), any(), any(), eq(stale.getAssignedAt()), anyDouble())).thenReturn(true);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(play));

                        verifyCredited(stale, credits);
                }

                @Test
                void xpFromOutsideScoresFeedsCommunityAndClanXpDrives() {
                        UserMission community = mission(MissionType.XP_IN_WINDOW);
                        community.setPool(MissionPool.community);
                        community.setUser(null);
                        community.getTemplate().setPool(MissionPool.community);
                        community.setTargetXp(100000);
                        UserMission clanDrive = clanRow(MissionType.XP_IN_WINDOW);
                        clanDrive.setUser(null);
                        when(userMissionRepository.findAllActiveByUser(USER_ID)).thenReturn(List.of());
                        when(userMissionRepository.findActiveSharedFor(USER_ID))
                                        .thenReturn(List.of(community, clanDrive));

                        service.creditXp(USER_ID, 150.0);

                        verify(contributionRepository).acceptContribution(eq(community.getId()), eq(USER_ID),
                                        eq(150.0), any(), any());
                        verify(contributionRepository).acceptContribution(eq(clanDrive.getId()), eq(USER_ID),
                                        eq(150.0), any(), any());
                }

                @Test
                void clanMissionPayoutsNeverFeedClanXpDrives() {
                        UserMission community = mission(MissionType.XP_IN_WINDOW);
                        community.setPool(MissionPool.community);
                        community.setUser(null);
                        community.getTemplate().setPool(MissionPool.community);
                        community.setTargetXp(100000);
                        UserMission clanDrive = clanRow(MissionType.XP_IN_WINDOW);
                        clanDrive.setUser(null);
                        when(userMissionRepository.findAllActiveByUser(USER_ID)).thenReturn(List.of());
                        when(userMissionRepository.findActiveSharedFor(USER_ID))
                                        .thenReturn(List.of(community, clanDrive));

                        service.creditMissionXp(USER_ID, clanDrive.getTemplate(), 150.0);

                        verify(contributionRepository).acceptContribution(eq(community.getId()), eq(USER_ID),
                                        eq(150.0), any(), any());
                        verify(contributionRepository, never()).acceptContribution(eq(clanDrive.getId()), anyLong(),
                                        anyDouble(), any(), any());
                }

                @Test
                void clearingAMemberRowCountsOnceTowardItsParent() {
                        UserMission parent = clanRow(MissionType.SCORES_N);
                        parent.setUser(null);
                        parent.setTargetCount(3);
                        UserMission memberRow = clanRow(MissionType.SCORES_N);
                        memberRow.setTargetCount(1);
                        memberRow.setParentMission(parent);
                        givenMissions(memberRow);
                        when(contributionRepository.acceptContribution(eq(parent.getId()), eq(USER_ID), eq(1.0),
                                        any(), any())).thenReturn(1.0);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(memberRow.getStatus()).isEqualTo(MissionStatus.completed);
                        verify(userMissionRepository).bankSharedProgress(parent.getId(), 1, 0.0);
                        verify(clanMissionService, never()).bankCompletion(any());
                }

                @Test
                void aParentThatIsAlreadyDoneTakesNoMoreClears() {
                        UserMission parent = clanRow(MissionType.SCORES_N);
                        parent.setUser(null);
                        parent.setStatus(MissionStatus.completed);
                        UserMission memberRow = clanRow(MissionType.SCORES_N);
                        memberRow.setTargetCount(1);
                        memberRow.setParentMission(parent);
                        givenMissions(memberRow);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(memberRow.getStatus()).isEqualTo(MissionStatus.completed);
                        verify(contributionRepository, never()).acceptContribution(any(), anyLong(), anyDouble(),
                                        any(), any());
                }

                @ParameterizedTest
                @CsvSource({ "1.0, 1", "0.0, 0" })
                void onlyTheFirstClearOfTheMapOfTheDayCountsForTheClan(double accepted, int times) {
                        UserMission mapOfTheDay = mission(MissionType.PLAY_SPECIFIC_MAP);
                        mapOfTheDay.setPool(MissionPool.community);
                        mapOfTheDay.setUser(null);
                        mapOfTheDay.getTemplate().setPool(MissionPool.community);
                        mapOfTheDay.setTargetMapDifficulty(MapDifficulty.builder().id(mapDifficultyId).build());
                        UserMission turnout = clanRow(MissionType.MEMBERS_PLAY_MAP_N);
                        turnout.setUser(null);
                        when(userMissionRepository.findAllActiveByUser(USER_ID)).thenReturn(List.of());
                        when(userMissionRepository.findActiveSharedFor(USER_ID))
                                        .thenReturn(List.of(turnout, mapOfTheDay));
                        when(contributionRepository.acceptContribution(eq(mapOfTheDay.getId()), eq(USER_ID), eq(1.0),
                                        eq(1.0), any())).thenReturn(accepted);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(false)));

                        verify(userMissionRepository, times(times)).raiseToClanTurnout(turnout.getId(),
                                        mapOfTheDay.getId());
                        verify(contributionRepository, times(times)).acceptContribution(eq(turnout.getId()),
                                        eq(USER_ID), eq(1.0), any(), any());
                }

                private UserMission missionGrind() {
                        UserMission grind = clanRow(MissionType.MISSIONS_COMPLETE_N);
                        grind.setUser(null);
                        grind.setTargetCount(15);
                        when(userMissionRepository.findActiveSharedFor(USER_ID)).thenReturn(List.of(grind));
                        return grind;
                }

                @ParameterizedTest
                @EnumSource(value = MissionPool.class, names = { "daily", "weekly" })
                void aClearedDailyOrWeeklyCountsOnceTowardTheMissionGrind(MissionPool pool) {
                        UserMission grind = missionGrind();
                        UserMission own = mission(MissionType.SCORES_N);
                        own.setPool(pool);
                        own.setTargetCount(1);
                        givenMissions(own);
                        when(contributionRepository.acceptContribution(eq(grind.getId()), eq(USER_ID), eq(1.0),
                                        any(), any())).thenReturn(1.0);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(own.getStatus()).isEqualTo(MissionStatus.completed);
                        verify(userMissionRepository).bankSharedProgress(grind.getId(), 1, 0.0);
                }

                @Test
                void clearingAClanMemberRowDoesNotFeedTheMissionGrind() {
                        UserMission grind = missionGrind();
                        UserMission memberRow = clanRow(MissionType.SCORES_N);
                        memberRow.setTargetCount(1);
                        givenMissions(memberRow);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(score(true)));

                        assertThat(memberRow.getStatus()).isEqualTo(MissionStatus.completed);
                        verify(contributionRepository, never()).acceptContribution(eq(grind.getId()), anyLong(),
                                        anyDouble(), any(), any());
                }
        }

        @Nested
        class MissionsFromYourOwnScores {

                private UserMission staleMission() {
                        UserMission m = mission(MissionType.STALE_PB_N);
                        m.getTemplate().setEventTargets(EventMissionTargets.builder().days(14).build());
                        m.setTargetDays(45);
                        m.setTargetCount(2);
                        m.setTargetThresholdAp(900.0);
                        m.setAssignedAt(Instant.now().minusSeconds(3600));
                        givenMissions(m);
                        return m;
                }

                @ParameterizedTest(name = "{0} AP, has an old PB: {1}, map already used up: {2} -> {3}")
                @CsvSource({ "900, true, false, 1", "899.9, true, false, 0", "950, true, true, 0", "950, false, false, 0" })
                void aStaleMapNeedsAnOldPbAndIsUsedUpByARecentOneOrACreditedPlay(double ap, boolean oldPb, boolean usedUp,
                                int progress) {
                        UserMission m = staleMission();
                        ScoreResponse play = score(false).toBuilder().ap(ap).build();
                        Instant oldBefore = play.getTimeSet().minus(Duration.ofDays(45));
                        lenient().when(scoreRepository.hasPbBefore(USER_ID, mapDifficultyId, oldBefore)).thenReturn(oldPb);
                        lenient().when(scoreRepository.hasPbOrQualifyingPlaySince(USER_ID, mapDifficultyId, play.getId(),
                                        play.getTimeSet(), oldBefore, m.getAssignedAt(), 900.0)).thenReturn(usedUp);

                        service.onScoreSubmitted(new ScoreSubmittedEvent(play));

                        assertThat(m.getProgressCount()).isEqualTo(progress);
                }

                @ParameterizedTest(name = "{0} -> {1}")
                @CsvSource({ "0.9702, completed", "0.9698, active" })
                void aScoreNearYourPbCountsWithoutBeatingIt(double acc, MissionStatus expected) {
                        UserMission m = mission(MissionType.NEAR_PB_ON_MAP);
                        m.setTargetMapDifficulty(MapDifficulty.builder().id(mapDifficultyId).build());
                        m.setTargetAcc(0.97);
                        givenMissions(m);
                        ScoreResponse play = score(false).toBuilder().accuracy(acc).build();

                        service.onScoreSubmitted(new ScoreSubmittedEvent(play));

                        assertThat(m.getStatus()).isEqualTo(expected);
                }

                @ParameterizedTest(name = "pauses {0} -> {1}")
                @CsvSource({ "0, 1", "1, 0", ", 0" })
                void onlyAPlayKnownToHaveNoPausesCounts(Integer pauses, int progress) {
                        UserMission m = mission(MissionType.NO_PAUSE_N);
                        m.setTargetCount(2);
                        givenMissions(m);
                        ScoreResponse play = score(false).toBuilder().pauses(pauses).build();

                        service.onScoreSubmitted(new ScoreSubmittedEvent(play));

                        assertThat(m.getProgressCount()).isEqualTo(progress);
                }

                @ParameterizedTest(name = "assigned {0}s after the play -> {1}")
                @CsvSource({ "-60, 1", "60, 0" })
                void latePausesOnlyFeedANoPauseMissionThatWasOpenDuringThePlay(int assignedAfter, int progress) {
                        ScoreResponse play = score(true).toBuilder().pauses(0).build();
                        UserMission noPause = mission(MissionType.NO_PAUSE_N);
                        noPause.setTargetCount(2);
                        noPause.setAssignedAt(play.getTimeSet().plusSeconds(assignedAfter));
                        UserMission playN = mission(MissionType.PLAY_N_MAPS);
                        playN.setTargetCount(2);
                        givenMissions(noPause, playN);

                        service.onScorePausesKnown(new ScorePausesKnownEvent(play));

                        assertThat(noPause.getProgressCount()).isEqualTo(progress);
                        assertThat(playN.getProgressCount()).isZero();
                }

                @ParameterizedTest(name = "{0} played {1}s after it was assigned -> {2}")
                @CsvSource({ "SNIPE_PLAYER_ON_MAP, 0, completed", "SNIPE_PLAYER_ON_MAP, -1, active",
                                "AP_GAIN_OVERALL, 60, active" })
                void anImportedScoreCountsForTheMissionsYouAlreadyHad(MissionType type, long seconds,
                                MissionStatus expected) {
                        Instant assignedAt = Instant.now().minusSeconds(3600);
                        UserMission m = mission(type);
                        m.setAssignedAt(assignedAt);
                        m.setTargetMapDifficulty(MapDifficulty.builder().id(mapDifficultyId).build());
                        m.setTargetScore(999_999);
                        m.setTargetAp(1.0);
                        givenMissions(m);
                        lenient().when(statisticsRepository.findActiveApGainOverPrevious(USER_ID, OVERALL))
                                        .thenReturn(Optional.of(5.0));

                        service.onScoreImported(new ScoreImportedEvent(score(true).toBuilder()
                                        .timeSet(assignedAt.plusSeconds(seconds)).build()));

                        assertThat(m.getStatus()).isEqualTo(expected);
                }

                @ParameterizedTest(name = "active {0}, {2} -> {1} -> {3}")
                @CsvSource({ "true, 10, 11, 1", "true, 10, , 1", "true, 11, 40, 0", "true, 7, 10, 0", "false, 5, , 0" })
                void aNewTopScoreHasToEnterTheTopOfThatMap(boolean active, int rank, Integer previousRank,
                                int progress) {
                        UserMission m = mission(MissionType.NEW_TOP_PLAY_N);
                        m.setTargetCount(2);
                        m.setTargetRank(10);
                        givenMissions(m);
                        ScoreResponse play = score(active).toBuilder().rankWhenSet(rank).build();
                        Score previous = previousRank == null ? null : Score.builder().rank(previousRank).build();
                        lenient().when(scoreRepository.findById(play.getId()))
                                        .thenReturn(Optional.of(Score.builder().supersedes(previous).build()));

                        service.onScoreSubmitted(new ScoreSubmittedEvent(play));

                        assertThat(m.getProgressCount()).isEqualTo(progress);
                }

                @ParameterizedTest(name = "{0} -> {1}")
                @CsvSource({ "0.9620, completed", "0.9619, active" })
                void anAccGainIsMeasuredFromThePbItReplaced(double acc, MissionStatus expected) {
                        UserMission m = mission(MissionType.PB_ACC_GAIN);
                        m.setTargetAcc(0.002);
                        givenMissions(m);
                        ScoreResponse play = score(true).toBuilder().accuracy(acc).build();
                        Score previous = Score.builder().score(960_000)
                                        .mapDifficulty(MapDifficulty.builder().maxScore(1_000_000).build()).build();
                        when(scoreRepository.findById(play.getId()))
                                        .thenReturn(Optional.of(Score.builder().supersedes(previous).build()));

                        service.onScoreSubmitted(new ScoreSubmittedEvent(play));

                        assertThat(m.getStatus()).isEqualTo(expected);
                }
        }
}
