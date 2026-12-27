package com.accsaber.backend.service.mission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.support.TransactionTemplate;

import com.accsaber.backend.model.entity.item.Item;
import com.accsaber.backend.model.entity.item.ItemSource;
import com.accsaber.backend.model.entity.mission.MissionContribution;
import com.accsaber.backend.model.entity.mission.Event;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionStatus;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.mission.MissionContributionRepository;
import com.accsaber.backend.repository.mission.MissionTemplateRepository;
import com.accsaber.backend.repository.mission.UserMissionRepository;
import com.accsaber.backend.service.clan.ClanMissionService;
import com.accsaber.backend.service.item.ItemAwardService;
import com.accsaber.backend.service.item.LevelUpAwardService;

@ExtendWith(MockitoExtension.class)
class SharedMissionServiceTest {

    @Mock
    private MissionTemplateRepository templateRepository;
    @Mock
    private UserMissionRepository userMissionRepository;
    @Mock
    private MissionContributionRepository contributionRepository;
    @Mock
    private SharedMissionContextLoader sharedMissionContextLoader;
    @Mock
    private MissionRowFactory missionRowFactory;
    @Mock
    private LevelUpAwardService levelUpAwardService;
    @Mock
    private ItemAwardService itemAwardService;
    @Mock
    private MissionProgressService missionProgressService;
    @Mock
    private ClanMissionService clanMissionService;
    @Mock
    private TransactionTemplate transactionTemplate;

    @InjectMocks
    private SharedMissionService service;

    private Event event;
    private Instant now;

    @BeforeEach
    void setUp() {
        now = Instant.now();
        event = Event.builder()
                .id(UUID.randomUUID())
                .title("Accursed: Totality")
                .startsAt(now.minus(21, ChronoUnit.DAYS))
                .endsAt(now.plus(21, ChronoUnit.DAYS))
                .active(true)
                .build();
    }

    @SuppressWarnings("unchecked")
    private void runTransactionsInline() {
        lenient().doAnswer(call -> {
            ((Consumer<TransactionStatus>) call.getArgument(0)).accept(null);
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());
        lenient().when(transactionTemplate.execute(any()))
                .thenAnswer(call -> ((TransactionCallback<Object>) call.getArgument(0)).doInTransaction(null));
    }

    private MissionTemplate weeklyTemplate(Instant unlocksAt, Instant completableUntil) {
        return MissionTemplate.builder()
                .id(UUID.randomUUID())
                .code("accursed_totality_community")
                .name("Gathering")
                .description("The community plays {count} ranked maps together this week.")
                .type(MissionType.PLAY_N_MAPS)
                .pool(MissionPool.community)
                .event(event)
                .unlocksAt(unlocksAt)
                .completableUntil(completableUntil)
                .fixedXp(250)
                .active(true)
                .build();
    }

    @Nested
    class WeeklyWindow {

        @Test
        void aWeeklyMissionIsNotReopenedOnceItsWeekIsOver() {
            MissionTemplate lastWeek = weeklyTemplate(
                    now.minus(21, ChronoUnit.DAYS), now.minus(14, ChronoUnit.DAYS));
            when(templateRepository.findActiveCommunityTemplates()).thenReturn(List.of(lastWeek));
            when(userMissionRepository.findTemplateIdsWithActiveCommunityMission()).thenReturn(List.of());

            assertThat(service.openMissing()).isZero();

            verify(userMissionRepository, never()).save(any());
            verify(missionRowFactory, never()).build(any(), any(), any());
        }

        @Test
        void aWeeklyMissionInsideItsWeekIsOpened() {
            MissionTemplate thisWeek = weeklyTemplate(
                    now.minus(1, ChronoUnit.DAYS), now.plus(6, ChronoUnit.DAYS));
            when(templateRepository.findActiveCommunityTemplates()).thenReturn(List.of(thisWeek));
            when(userMissionRepository.findTemplateIdsWithActiveCommunityMission()).thenReturn(List.of());
            when(userMissionRepository.countByTemplate_IdAndUserIsNullAndStatus(
                    thisWeek.getId(), MissionStatus.completed)).thenReturn(0L);
            when(missionRowFactory.build(null, thisWeek, event)).thenReturn(new UserMission());
            runTransactionsInline();

            assertThat(service.openMissing()).isEqualTo(1);

            verify(userMissionRepository).save(any(UserMission.class));
        }

        @Test
        void aWeeklyMissionAlreadyClearedIsNotReopenedWithinItsWeek() {
            MissionTemplate thisWeek = weeklyTemplate(
                    now.minus(1, ChronoUnit.DAYS), now.plus(6, ChronoUnit.DAYS));
            when(templateRepository.findActiveCommunityTemplates()).thenReturn(List.of(thisWeek));
            when(userMissionRepository.findTemplateIdsWithActiveCommunityMission()).thenReturn(List.of());
            when(userMissionRepository.countByTemplate_IdAndUserIsNullAndStatus(
                    thisWeek.getId(), MissionStatus.completed)).thenReturn(1L);

            assertThat(service.openMissing()).isZero();

            verify(userMissionRepository, never()).save(any());
        }

        @Test
        void aMissionWhoseWeekRanOutUnfinishedPaysNobody() {
            UUID missionId = UUID.randomUUID();
            UserMission expired = communityRow(missionId, MissionStatus.expired);
            when(userMissionRepository.findSharedById(missionId)).thenReturn(Optional.of(expired));

            service.payRewards(missionId);

            verify(contributionRepository, never()).findUnrewarded(any(), any());
            verify(contributionRepository, never()).markRewarded(any(), anyLong(), any());
            verify(levelUpAwardService, never()).addMissionXp(anyLong(), any(), any());
            verify(itemAwardService, never()).awardSystem(anyLong(), any(), any(), any(), any());
        }
    }

    @Nested
    class Payout {

        @Test
        void everyContributorIsPaidOldestFirst() {
            UUID missionId = UUID.randomUUID();
            UserMission completed = communityRow(missionId, MissionStatus.completed);
            when(userMissionRepository.findSharedById(missionId)).thenReturn(Optional.of(completed));
            when(contributionRepository.findUnrewarded(eq(missionId), any()))
                    .thenReturn(List.of(contribution(11L), contribution(22L)))
                    .thenReturn(List.of());
            when(contributionRepository.markRewarded(eq(missionId), anyLong(), any())).thenReturn(1);
            runTransactionsInline();

            service.payRewards(missionId);

            InOrder order = inOrder(levelUpAwardService);
            order.verify(levelUpAwardService).addMissionXp(eq(11L), any(), eq(250.0));
            order.verify(levelUpAwardService).addMissionXp(eq(22L), any(), eq(250.0));
            verify(itemAwardService).awardSystem(eq(11L), any(), eq(ItemSource.mission), eq(missionId.toString()), any());
            verify(itemAwardService).awardSystem(eq(22L), any(), eq(ItemSource.mission), eq(missionId.toString()), any());
            verify(missionProgressService).creditMissionXp(eq(11L), any(), eq(250.0));
            verify(missionProgressService).creditMissionXp(eq(22L), any(), eq(250.0));
        }

        @Test
        void yesterdaysMapOfTheDayNeverFillsTodaysXpMissions() {
            UUID missionId = UUID.randomUUID();
            UserMission closed = communityRow(missionId, MissionStatus.completed);
            closed.getTemplate().setType(MissionType.PLAY_SPECIFIC_MAP);
            when(userMissionRepository.findSharedById(missionId)).thenReturn(Optional.of(closed));
            when(contributionRepository.findUnrewarded(eq(missionId), any()))
                    .thenReturn(List.of(contribution(11L)))
                    .thenReturn(List.of());
            when(contributionRepository.markRewarded(eq(missionId), eq(11L), any())).thenReturn(1);
            runTransactionsInline();

            service.payRewards(missionId);

            verify(levelUpAwardService).addMissionXp(eq(11L), any(), eq(250.0));
            verify(missionProgressService, never()).creditMissionXp(anyLong(), any(), any());
        }

        @Test
        void aContributorAlreadyPaidIsNotPaidTwice() {
            UUID missionId = UUID.randomUUID();
            UserMission completed = communityRow(missionId, MissionStatus.completed);
            when(userMissionRepository.findSharedById(missionId)).thenReturn(Optional.of(completed));
            when(contributionRepository.findUnrewarded(eq(missionId), any()))
                    .thenReturn(List.of(contribution(11L)))
                    .thenReturn(List.of());
            when(contributionRepository.markRewarded(eq(missionId), eq(11L), any())).thenReturn(0);
            runTransactionsInline();

            service.payRewards(missionId);

            verify(levelUpAwardService, never()).addMissionXp(anyLong(), any(), any());
            verify(itemAwardService, never()).awardSystem(anyLong(), any(), any(), any(), any());
        }

        @Test
        void aClanMissionPaysItsBiggestContributorsFirst() {
            UUID missionId = UUID.randomUUID();
            UserMission completed = communityRow(missionId, MissionStatus.completed);
            completed.setPool(MissionPool.clan);
            when(userMissionRepository.findSharedById(missionId)).thenReturn(Optional.of(completed));
            when(contributionRepository.findUnrewarded(eq(missionId), any())).thenReturn(List.of());

            service.payRewards(missionId);

            verify(contributionRepository).findUnrewarded(missionId, PageRequest.of(0, 200,
                    Sort.by(Sort.Direction.DESC, "contribution").and(Sort.by("firstAt"))));
        }

        @Test
        void aClanContributorUnderTheMinimumShareIsClosedOutUnpaid() {
            UUID missionId = UUID.randomUUID();
            UserMission completed = communityRow(missionId, MissionStatus.completed);
            completed.setPool(MissionPool.clan);
            when(userMissionRepository.findSharedById(missionId)).thenReturn(Optional.of(completed));
            when(clanMissionService.minRewardedContribution(completed)).thenReturn(2.0);
            MissionContribution passenger = contribution(22L);
            passenger.setContribution(1.0);
            when(contributionRepository.findUnrewarded(eq(missionId), any()))
                    .thenReturn(List.of(contribution(11L), passenger))
                    .thenReturn(List.of());
            when(contributionRepository.markRewarded(eq(missionId), anyLong(), any())).thenReturn(1);
            runTransactionsInline();

            service.payRewards(missionId);

            verify(contributionRepository).markRewarded(eq(missionId), eq(22L), any());
            verify(levelUpAwardService).addMissionXp(eq(11L), any(), eq(250.0));
            verify(levelUpAwardService, never()).addMissionXp(eq(22L), any(), any());
            verify(itemAwardService).awardSystem(eq(11L), any(), any(), any(), any());
            verify(itemAwardService, never()).awardSystem(eq(22L), any(), any(), any(), any());
        }
    }

    private UserMission communityRow(UUID id, MissionStatus status) {
        return UserMission.builder()
                .id(id)
                .template(weeklyTemplate(now.minus(8, ChronoUnit.DAYS), now.minus(1, ChronoUnit.DAYS)))
                .pool(MissionPool.community)
                .status(status)
                .xpReward(250)
                .itemReward(Item.builder().id(UUID.randomUUID()).name("Spooky '26 Crate").build())
                .progressCount(0)
                .progressAp(0.0)
                .build();
    }

    private MissionContribution contribution(Long userId) {
        return MissionContribution.builder()
                .user(User.builder().id(userId).build())
                .contribution(5.0)
                .firstAt(now)
                .lastAt(now)
                .build();
    }
}
