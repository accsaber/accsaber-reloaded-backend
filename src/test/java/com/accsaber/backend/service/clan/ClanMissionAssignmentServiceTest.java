package com.accsaber.backend.service.clan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.stream.LongStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import com.accsaber.backend.config.ClanProperties;
import com.accsaber.backend.model.dto.EventMissionTargets;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.chat.ChatEvent;
import com.accsaber.backend.model.entity.clan.Clan;
import com.accsaber.backend.model.entity.clan.ClanMember;
import com.accsaber.backend.model.entity.item.Item;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.repository.clan.ClanMemberRepository;
import com.accsaber.backend.repository.clan.ClanRepository;
import com.accsaber.backend.repository.mission.MissionTemplateRepository;
import com.accsaber.backend.repository.mission.UserMissionRepository;
import com.accsaber.backend.service.mission.MissionAssignmentContext;
import com.accsaber.backend.service.mission.MissionAssignmentService;
import com.accsaber.backend.service.mission.MissionBuilderService;
import com.accsaber.backend.service.mission.MissionPlayTargets;
import com.accsaber.backend.service.mission.MissionRolloverService;
import com.accsaber.backend.service.mission.MissionRowFactory;

@ExtendWith(MockitoExtension.class)
class ClanMissionAssignmentServiceTest {

    private static final Instant WEEK_END = Instant.parse("2026-09-21T02:00:00Z");

    @Mock
    private ClanRepository clanRepository;
    @Mock
    private ClanMemberRepository memberRepository;
    @Mock
    private MissionTemplateRepository templateRepository;
    @Mock
    private UserMissionRepository userMissionRepository;
    @Mock
    private MissionAssignmentService missionAssignmentService;
    @Mock
    private MissionBuilderService builderService;
    @Mock
    private MissionRowFactory rowFactory;
    @Mock
    private MissionPlayTargets playTargets;
    @Mock
    private ClanPace pace;
    @Mock
    private MissionRolloverService rolloverService;
    @Mock
    private TransactionTemplate transactionTemplate;
    @Mock
    private Executor backfillExecutor;
    @Mock
    private ClanChatChannel clanChatChannel;

    private final ClanProperties clanProperties = new ClanProperties();
    private ClanMissionAssignmentService service;

    private final Clan clan = Clan.builder().id(UUID.randomUUID()).build();

    @BeforeEach
    void setUp() {
        service = new ClanMissionAssignmentService(clanRepository, memberRepository, templateRepository,
                userMissionRepository, missionAssignmentService, builderService,
                new ClanMissionOpener(userMissionRepository, missionAssignmentService, builderService, playTargets,
                        rowFactory, pace, clanProperties),
                rolloverService,
                clanProperties, transactionTemplate, clanChatChannel, backfillExecutor);
        lenient().when(clanRepository.findByIdAndActiveTrue(clan.getId())).thenReturn(Optional.of(clan));
        lenient().when(rolloverService.nextRollover(eq(MissionPool.clan), any())).thenReturn(WEEK_END);
        lenient().when(userMissionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(builderService.rollCrateDrop(any(), any(), any()))
                .thenAnswer(inv -> inv.<MissionTemplate>getArgument(0).getAwardsItem());
    }

    private MissionTemplate template(EventMissionTargets targets) {
        return MissionTemplate.builder().id(UUID.randomUUID()).type(MissionType.SCORES_N).pool(MissionPool.clan)
                .eventTargets(targets).awardsItem(Item.builder().id(UUID.randomUUID()).build()).build();
    }

    private EventMissionTargets counterTargets(int count) {
        return EventMissionTargets.builder().count(count).build();
    }

    private void slots(int amount, MissionTemplate... templates) {
        when(templateRepository.findByPoolAndActiveTrue(MissionPool.clan)).thenReturn(List.of(templates));
        clanProperties.setMissionSlots(amount);
        when(builderService.weightedPickExcluding(anyList(), any(Random.class), any())).thenAnswer(inv -> {
            List<MissionTemplate> pool = inv.getArgument(0);
            Set<UUID> tried = inv.getArgument(2);
            return pool.stream().filter(t -> !tried.contains(t.getId())).findFirst().orElse(null);
        });
    }

    private MissionAssignmentContext context(Long userId, boolean plays) {
        return new MissionAssignmentContext(userId, plays ? List.of(Category.builder().build()) : List.of(), Map.of(),
                Map.of());
    }

    @Test
    void aClanOnlyGetsMissionsOnceItIsTwoDaysOld() {
        ArgumentCaptor<Instant> now = ArgumentCaptor.forClass(Instant.class);
        ArgumentCaptor<Instant> createdBefore = ArgumentCaptor.forClass(Instant.class);

        service.clansWithoutMissions();

        verify(userMissionRepository).findClanIdsWithoutCurrentMissions(now.capture(), createdBefore.capture());
        assertThat(Duration.between(createdBefore.getValue(), now.getValue())).isEqualTo(Duration.ofDays(2));
    }

    @Test
    void aCounterOpensWithItsTargetsScaledByHeadcount() {
        clanProperties.setRosterReferenceMembers(5.0);
        MissionTemplate counter = template(counterTargets(25));
        slots(1, counter);
        when(memberRepository.findOpenUserIds(clan.getId())).thenReturn(List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L,
                10L));
        when(rowFactory.build(null, counter, null)).thenReturn(UserMission.builder().template(counter)
                .pool(MissionPool.clan).targetCount(25).build());

        assertThat(service.fill(clan.getId())).isEqualTo(1);

        ArgumentCaptor<UserMission> saved = ArgumentCaptor.forClass(UserMission.class);
        verify(userMissionRepository).save(saved.capture());
        assertThat(saved.getValue().getTargetCount()).isEqualTo(50);
        assertThat(saved.getValue().getClan()).isSameAs(clan);
        assertThat(saved.getValue().getExpiresAt()).isEqualTo(WEEK_END);
    }

    @Test
    void aClanWithAPaceIsSizedByItAndNotByHeadcount() {
        MissionTemplate counter = template(counterTargets(12));
        slots(1, counter);
        List<Long> members = List.of(1L, 2L, 3L, 4L, 5L);
        when(memberRepository.findOpenUserIds(clan.getId())).thenReturn(members);
        when(pace.target(counter, members, WEEK_END)).thenReturn(OptionalInt.of(4));
        UserMission row = UserMission.builder().template(counter).targetCount(12).build();
        when(rowFactory.build(null, counter, null)).thenReturn(row);

        service.fill(clan.getId());

        assertThat(row.getTargetCount()).isEqualTo(4);
        assertThat(row.getTargetXp()).isNull();
    }

    @ParameterizedTest(name = "{0} with {1} members, {2} of them recording plays -> {3}")
    @CsvSource(nullValues = "-", value = { "PLAYTIME_IN_WINDOW, 10, 3, 4320", "PLAYTIME_IN_WINDOW, 10, 0, -",
            "SNIPE_CLANMATE_ANY_MAP, 1, 1, -", "SNIPE_CLANMATE_ANY_MAP, 2, 0, 2880" })
    void aCounterOnlyOpensForMembersWhoCanAddToIt(MissionType type, int size, int recording, Integer target) {
        clanProperties.setRosterReferenceMembers(5.0);
        MissionTemplate counter = template(counterTargets(7200));
        counter.setType(type);
        slots(1, counter);
        List<Long> members = LongStream.rangeClosed(1, size).boxed().toList();
        when(memberRepository.findOpenUserIds(clan.getId())).thenReturn(members);
        lenient().when(playTargets.countPlayersRecording(members)).thenReturn(recording);
        UserMission row = UserMission.builder().template(counter).targetCount(7200).build();
        lenient().when(rowFactory.build(null, counter, null)).thenReturn(row);

        assertThat(service.fill(clan.getId())).isEqualTo(target == null ? 0 : 1);

        if (target != null) {
            assertThat(row.getTargetCount()).isEqualTo(target);
        }
    }

    @Test
    void aCounterCarriesTheCrateItRolled() {
        clanProperties.setRosterReferenceMembers(5.0);
        MissionTemplate counter = template(counterTargets(25));
        counter.setAwardsItem(null);
        Item crate = Item.builder().id(UUID.randomUUID()).build();
        slots(1, counter);
        when(missionAssignmentService.activeCrateSentinel()).thenReturn(crate);
        doReturn(crate).when(builderService).rollCrateDrop(eq(counter), any(), eq(crate));
        when(memberRepository.findOpenUserIds(clan.getId())).thenReturn(List.of(1L));
        when(rowFactory.build(null, counter, null)).thenReturn(UserMission.builder().template(counter)
                .pool(MissionPool.clan).targetCount(25).build());

        service.fill(clan.getId());

        ArgumentCaptor<UserMission> saved = ArgumentCaptor.forClass(UserMission.class);
        verify(userMissionRepository).save(saved.capture());
        assertThat(saved.getValue().getItemReward()).isSameAs(crate);
    }

    @Test
    void aPerMemberMissionGivesEachPlayingMemberTheirOwnRowAndCapsTheClearsAtTheRowsBuilt() {
        clanProperties.setMissionClears(2);
        clanProperties.setRosterReferenceMembers(2.0);
        MissionTemplate perMember = template(null);
        perMember.setFixedXp(150);
        slots(1, perMember);
        when(memberRepository.findOpenUserIds(clan.getId())).thenReturn(List.of(1L, 2L, 3L));
        when(missionAssignmentService.contextFor(1L)).thenReturn(context(1L, true));
        when(missionAssignmentService.contextFor(2L)).thenReturn(context(2L, true));
        when(missionAssignmentService.contextFor(3L)).thenReturn(context(3L, false));
        when(builderService.pickAndBuild(argThat(draw -> WEEK_END.equals(draw.expiresAt())
                && draw.pool() == MissionPool.clan), eq(List.of(perMember)), any())).thenAnswer(inv -> UserMission.builder().template(perMember).pool(MissionPool.clan)
                        .itemReward(perMember.getAwardsItem()).build());

        assertThat(service.fill(clan.getId())).isEqualTo(1);

        ArgumentCaptor<UserMission> parent = ArgumentCaptor.forClass(UserMission.class);
        verify(userMissionRepository).save(parent.capture());
        assertThat(parent.getValue().getTargetCount()).isEqualTo(2);
        assertThat(parent.getValue().getItemReward()).isSameAs(perMember.getAwardsItem());
        assertThat(parent.getValue().getXpReward()).isEqualTo(150);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<UserMission>> rows = ArgumentCaptor.forClass(List.class);
        verify(userMissionRepository).saveAll(rows.capture());
        assertThat(rows.getValue()).hasSize(2).allSatisfy(row -> {
            assertThat(row.getParentMission()).isSameAs(parent.getValue());
            assertThat(row.getClan()).isSameAs(clan);
            assertThat(row.getItemReward()).isNull();
        });
    }

    @Test
    void aPerMemberMissionNobodyCanTakeLeavesTheSlotForTheNextTemplate() {
        MissionTemplate perMember = template(null);
        MissionTemplate counter = template(counterTargets(10));
        slots(1, perMember, counter);
        when(memberRepository.findOpenUserIds(clan.getId())).thenReturn(List.of(1L));
        when(missionAssignmentService.contextFor(1L)).thenReturn(context(1L, false));
        when(rowFactory.build(null, counter, null)).thenReturn(UserMission.builder().template(counter)
                .pool(MissionPool.clan).targetCount(10).build());

        assertThat(service.fill(clan.getId())).isEqualTo(1);

        verify(userMissionRepository, never()).saveAll(any());
        verify(rowFactory).build(null, counter, null);
    }

    @Test
    void theClanNeverOpensMoreThanItsSlots() {
        slots(2, template(counterTargets(1)), template(counterTargets(2)), template(counterTargets(3)));
        when(memberRepository.findOpenUserIds(clan.getId())).thenReturn(List.of(1L));
        when(rowFactory.build(any(), any(), any())).thenAnswer(inv -> UserMission.builder()
                .template(inv.getArgument(1)).pool(MissionPool.clan).targetCount(1).build());

        assertThat(service.fill(clan.getId())).isEqualTo(2);
        verify(clanChatChannel).announce(clan, ChatNotice.of(ChatEvent.missions_refreshed));
    }

    @Test
    void aLoginFillsTheMemberRowsThePlayerIsMissing() {
        MissionTemplate perMember = template(null);
        UserMission parent = UserMission.builder().id(UUID.randomUUID()).template(perMember).pool(MissionPool.clan)
                .clan(clan).expiresAt(WEEK_END).build();
        when(memberRepository.findOpenByUserId(7L)).thenReturn(Optional.of(ClanMember.builder().clan(clan).build()));
        when(userMissionRepository.findPerMemberParentsMissing(eq(clan.getId()), eq(7L), any()))
                .thenReturn(List.of(parent));
        when(missionAssignmentService.contextFor(7L)).thenReturn(context(7L, true));
        when(builderService.pickAndBuild(argThat(draw -> WEEK_END.equals(draw.expiresAt())
                && draw.pool() == MissionPool.clan), eq(List.of(perMember)), any())).thenReturn(UserMission.builder().template(perMember).pool(MissionPool.clan)
                        .build());
        doAnswer(inv -> {
            inv.<Runnable>getArgument(0).run();
            return null;
        }).when(backfillExecutor).execute(any());
        doAnswer(inv -> {
            inv.<Consumer<TransactionStatus>>getArgument(0).accept(null);
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());

        service.fillMemberRowsAsync(7L);

        ArgumentCaptor<UserMission> saved = ArgumentCaptor.forClass(UserMission.class);
        verify(userMissionRepository).save(saved.capture());
        assertThat(saved.getValue().getParentMission()).isSameAs(parent);
        assertThat(saved.getValue().getClan()).isSameAs(clan);
    }
}
