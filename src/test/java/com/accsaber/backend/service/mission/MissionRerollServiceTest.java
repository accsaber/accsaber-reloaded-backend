package com.accsaber.backend.service.mission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.accsaber.backend.exception.ConflictException;
import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.model.dto.response.mission.MissionResponse;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.item.Item;
import com.accsaber.backend.model.entity.item.ItemType;
import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionStatus;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.mission.UserMissionRepository;

class MissionRerollServiceTest {

    private static final Long USER_ID = 42L;

    private final UserMissionRepository missions = mock(UserMissionRepository.class);
    private final MissionAssignmentService assignment = mock(MissionAssignmentService.class);
    private final MissionBuilderService builder = mock(MissionBuilderService.class);
    private final MissionRerollService service = new MissionRerollService(missions, assignment, builder,
            new MissionRolloverService());

    private final MissionTemplate snipe = template(MissionType.SNIPE_PLAYER_ON_MAP);
    private final MissionTemplate xpGoal = template(MissionType.XP_IN_WINDOW);
    private final MissionTemplate newScores = template(MissionType.SCORES_N);
    private final Item crate = Item.builder().id(UUID.randomUUID()).name("Crate")
            .type(ItemType.builder().id(UUID.randomUUID()).key("crate").build()).build();

    @BeforeEach
    void setUp() {
        List<MissionTemplate> templates = List.of(snipe, xpGoal, newScores);
        when(assignment.loadPoolCache()).thenReturn(new MissionPoolCache(templates, templates, List.of(), null));
        when(assignment.contextFor(USER_ID))
                .thenReturn(new MissionAssignmentContext(USER_ID, List.of(), Map.of(), Map.of()));
        when(missions.saveAndFlush(any())).thenAnswer(call -> {
            UserMission saved = call.getArgument(0);
            saved.setId(UUID.randomUUID());
            return saved;
        });
    }

    @Test
    void theNewMissionKeepsTheBandAndTheItem() {
        UserMission old = open(MissionPool.daily, MissionBand.hard);
        old.setItemReward(crate);
        when(builder.pickAndBuild(any(), eq(List.of(snipe, xpGoal, newScores)), eq(Set.of())))
                .thenReturn(built(xpGoal, MissionBand.easy));
        when(builder.pickAndBuild(any(), eq(List.of(snipe, newScores)), eq(Set.of())))
                .thenReturn(built(newScores, MissionBand.hard));

        MissionResponse rerolled = service.reroll(USER_ID, old.getId());

        assertThat(rerolled.getType()).isEqualTo("SCORES_N");
        assertThat(rerolled.getBand()).isEqualTo("hard");
        assertThat(rerolled.getItemReward().getId()).isEqualTo(crate.getId());
        assertThat(old.getStatus()).isEqualTo(MissionStatus.rerolled);
    }

    @Test
    void aWeeklyCanLandInAnotherCategoryAndNeverGainsAnItem() {
        UserMission old = open(MissionPool.weekly, MissionBand.extreme);
        Category trueAcc = Category.builder().id(UUID.randomUUID()).code("true_acc").build();
        Category techAcc = Category.builder().id(UUID.randomUUID()).code("tech_acc").build();
        old.setCategory(trueAcc);
        when(assignment.contextFor(USER_ID))
                .thenReturn(new MissionAssignmentContext(USER_ID, List.of(trueAcc, techAcc), Map.of(), Map.of()));
        UserMission replacement = built(newScores, MissionBand.extreme);
        replacement.setCategory(techAcc);
        replacement.setItemReward(crate);
        when(builder.pickAndBuildForCategory(any(), any(), eq(techAcc), any()))
                .thenReturn(replacement);

        MissionResponse rerolled = service.reroll(USER_ID, old.getId());

        assertThat(rerolled.getCategoryCode()).isEqualTo("tech_acc");
        assertThat(rerolled.getItemReward()).isNull();
    }

    @Test
    void theFourthRerollOfTheWeekIsRefused() {
        UserMission old = open(MissionPool.daily, MissionBand.easy);
        when(missions.countRerolledSince(anyLong(), any())).thenReturn(3L);

        assertThatThrownBy(() -> service.reroll(USER_ID, old.getId())).isInstanceOf(ConflictException.class);

        assertThat(old.getStatus()).isEqualTo(MissionStatus.active);
        verify(missions, never()).saveAndFlush(any());
    }

    @Test
    void theMissionStaysWhenNothingElseCanBeBuilt() {
        UserMission old = open(MissionPool.daily, MissionBand.easy);

        assertThatThrownBy(() -> service.reroll(USER_ID, old.getId())).isInstanceOf(ConflictException.class);

        assertThat(old.getStatus()).isEqualTo(MissionStatus.active);
        verify(missions, never()).saveAndFlush(any());
    }

    @Test
    void anEventMissionCannotBeRerolled() {
        UserMission old = open(MissionPool.event, MissionBand.easy);

        assertThatThrownBy(() -> service.reroll(USER_ID, old.getId())).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void aMissionPastItsResetCannotBeRerolled() {
        UserMission old = open(MissionPool.daily, MissionBand.easy);
        old.setExpiresAt(Instant.now().minusSeconds(1));

        assertThatThrownBy(() -> service.reroll(USER_ID, old.getId())).isInstanceOf(ResourceNotFoundException.class);
    }

    private UserMission open(MissionPool pool, MissionBand band) {
        UserMission mission = built(snipe, band);
        mission.setId(UUID.randomUUID());
        mission.setPool(pool);
        when(missions.findActiveByUserForUpdate(eq(USER_ID), any())).thenReturn(List.of(mission));
        return mission;
    }

    private static UserMission built(MissionTemplate template, MissionBand band) {
        return UserMission.builder().user(User.builder().id(USER_ID).build()).template(template)
                .pool(MissionPool.daily).band(band).expiresAt(Instant.now().plus(Duration.ofHours(5))).build();
    }

    private static MissionTemplate template(MissionType type) {
        return MissionTemplate.builder().id(UUID.randomUUID()).code(type.name()).name(type.name())
                .description(type.name()).type(type).build();
    }
}
