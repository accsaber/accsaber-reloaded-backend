package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;

import com.accsaber.backend.PostgresQueryTest;
import com.accsaber.backend.model.dto.MilestoneQuerySpec;
import com.accsaber.backend.model.dto.MilestoneQuerySpec.SelectSpec;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.item.Item;
import com.accsaber.backend.model.entity.item.ItemSource;
import com.accsaber.backend.model.entity.item.ItemType;
import com.accsaber.backend.model.entity.item.TradeItemSide;
import com.accsaber.backend.model.entity.item.UserItemLink;
import com.accsaber.backend.model.entity.item.UserItemTrade;
import com.accsaber.backend.model.entity.item.UserItemTradeItem;
import com.accsaber.backend.model.entity.map.Difficulty;
import com.accsaber.backend.model.entity.map.Map;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapDifficultyStatus;
import com.accsaber.backend.model.entity.milestone.Milestone;
import com.accsaber.backend.model.entity.milestone.MilestoneSet;
import com.accsaber.backend.model.entity.milestone.MilestoneStatus;
import com.accsaber.backend.model.entity.milestone.UserMilestoneLink;
import com.accsaber.backend.model.entity.milestone.UserMilestoneSetBonus;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionStatus;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.score.Score;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.CurveRepository;
import com.accsaber.backend.repository.campaign.UserCampaignScoreRepository;
import com.accsaber.backend.repository.clan.war.ClanWarHitRepository;
import com.accsaber.backend.repository.clan.war.ClanWarRepository;
import com.accsaber.backend.repository.item.ItemModifierRepository;
import com.accsaber.backend.repository.item.ItemRepository;
import com.accsaber.backend.repository.item.UnusualEffectRepository;
import com.accsaber.backend.repository.item.UserItemLinkRepository;
import com.accsaber.backend.repository.milestone.LevelThresholdRepository;
import com.accsaber.backend.repository.milestone.MilestoneItemRepository;
import com.accsaber.backend.repository.milestone.MilestoneRepository;
import com.accsaber.backend.repository.milestone.MilestoneSetItemRepository;
import com.accsaber.backend.repository.milestone.MilestoneSetRepository;
import com.accsaber.backend.repository.milestone.UserMilestoneLinkRepository;
import com.accsaber.backend.repository.milestone.UserMilestoneSetBonusRepository;
import com.accsaber.backend.repository.mission.UserMissionRepository;
import com.accsaber.backend.repository.score.ScoreRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.service.item.ItemAwardService;
import com.accsaber.backend.service.item.ItemEquipService;
import com.accsaber.backend.service.item.LevelUpAwardService;
import com.accsaber.backend.service.item.ModifierResolver;
import com.accsaber.backend.service.milestone.LevelService;
import com.accsaber.backend.service.milestone.MilestoneEvaluationService;
import com.accsaber.backend.service.milestone.MilestoneQueryBuilderService;
import com.accsaber.backend.service.milestone.MilestoneRevocationService;
import com.accsaber.backend.service.milestone.source.ItemSources;
import com.accsaber.backend.service.milestone.source.MapSources;
import com.accsaber.backend.service.milestone.source.MilestoneSourceRegistry;
import com.accsaber.backend.service.milestone.source.PlayerSources;
import com.accsaber.backend.service.milestone.source.ProgressSources;
import com.accsaber.backend.service.milestone.source.ProgressionSources;
import com.accsaber.backend.service.milestone.source.ScoreSources;
import com.accsaber.backend.service.milestone.sql.MilestoneSqlCompiler;
import com.accsaber.backend.service.mission.MissionProgressService;
import com.accsaber.backend.service.notification.NotificationService;
import com.accsaber.backend.service.player.DuplicateUserService;

import jakarta.persistence.EntityManager;

@Import({ MilestoneSourceRegistry.class, MilestoneSqlCompiler.class, ScoreSources.class, MapSources.class,
        PlayerSources.class, ProgressionSources.class, ItemSources.class, ProgressSources.class,
        MilestoneQueryBuilderService.class })
class ScoreRemovalIntegrationTest extends PostgresQueryTest {

    private static final Long PLAYER = 76561190000000801L;
    private static final Instant SET_AT = Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MICROS);

    @Autowired
    private EntityManager entityManager;
    @Autowired
    private ScoreRepository scoreRepository;
    @Autowired
    private ClanWarHitRepository warHitRepository;
    @Autowired
    private ClanWarRepository warRepository;
    @Autowired
    private UserCampaignScoreRepository campaignScoreRepository;
    @Autowired
    private UserMilestoneLinkRepository milestoneLinkRepository;
    @Autowired
    private UserMilestoneSetBonusRepository setBonusRepository;
    @Autowired
    private MilestoneRepository milestoneRepository;
    @Autowired
    private UserMissionRepository missionRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ItemRepository itemRepository;
    @Autowired
    private UserItemLinkRepository itemLinkRepository;
    @Autowired
    private ItemModifierRepository itemModifierRepository;
    @Autowired
    private UnusualEffectRepository unusualEffectRepository;
    @Autowired
    private LevelThresholdRepository levelThresholdRepository;
    @Autowired
    private CurveRepository curveRepository;
    @Autowired
    private MilestoneQueryBuilderService queryBuilderService;
    @Autowired
    private MilestoneSourceRegistry sourceRegistry;

    private ScoreDeletionService deletionService;
    private MilestoneRevocationService revocationService;
    private LevelUpAwardService levelUpAwardService;
    private User player;
    private Item badge;
    private MapDifficulty wrongMap;
    private Score wrongScore;

    @BeforeEach
    void seed() {
        ItemAwardService itemAwardService = new ItemAwardService(itemRepository, itemLinkRepository, userRepository,
                mock(DuplicateUserService.class), itemModifierRepository, unusualEffectRepository,
                mock(ModifierResolver.class), mock(NotificationService.class), mock(ItemEquipService.class));
        deletionService = new ScoreDeletionService(scoreRepository, warHitRepository, warRepository,
                campaignScoreRepository, milestoneLinkRepository, missionRepository, itemAwardService);
        levelUpAwardService = new LevelUpAwardService(
                new LevelService(levelThresholdRepository, curveRepository, itemRepository),
                levelThresholdRepository, itemRepository, itemAwardService, userRepository);
        MilestoneEvaluationService evaluationService = new MilestoneEvaluationService(milestoneRepository,
                mock(MilestoneItemRepository.class), mock(MilestoneSetItemRepository.class),
                mock(MilestoneSetRepository.class), milestoneLinkRepository, setBonusRepository, userRepository,
                queryBuilderService, itemAwardService, itemLinkRepository, levelUpAwardService,
                mock(MissionProgressService.class), sourceRegistry, mock(ApplicationEventPublisher.class));
        revocationService = new MilestoneRevocationService(milestoneRepository, milestoneLinkRepository,
                setBonusRepository, userRepository, evaluationService, itemAwardService);

        player = User.builder().id(PLAYER).name("Player").country("BR").totalXp(150_000.0).build();
        entityManager.persist(player);
        ItemType type = ItemType.builder().key("badge-" + UUID.randomUUID()).name("Badge").build();
        entityManager.persist(type);
        badge = Item.builder().type(type).name("Badge").build();
        entityManager.persist(badge);

        score(difficulty(), 800.0, 5_000.0, SET_AT.minus(30, ChronoUnit.DAYS));
        wrongMap = difficulty();
        wrongScore = score(wrongMap, 1_187.0, 796.0, SET_AT);
        entityManager.flush();
    }

    @Test
    void takesBackOnlyWhatTheScoreEarned() {
        Milestone anyScore = milestone("COUNT", "id", 1);
        Milestone thousandAp = milestone("MAX", "ap", 1_000);
        complete(anyScore);
        complete(thousandAp);
        claimSetBonus(anyScore.getMilestoneSet());
        claimSetBonus(thousandAp.getMilestoneSet());
        UUID kept = item(ItemSource.milestone, anyScore.getId(), false);
        UUID listed = item(ItemSource.milestone, thousandAp.getId(), true);
        UUID offered = item(ItemSource.milestone, thousandAp.getId(), false);
        offerInTrade(offered);
        item(ItemSource.milestone, thousandAp.getId(), false);
        item(ItemSource.milestone_set, thousandAp.getMilestoneSet().getId(), false);
        UUID levelOne = item(ItemSource.level, 1, false);
        item(ItemSource.level, 50, false);

        remove();

        assertThat(milestoneLinkRepository.findByUser_Id(PLAYER))
                .extracting(link -> link.getMilestone().getId()).containsExactly(anyScore.getId());
        assertThat(setBonusRepository.findAll())
                .extracting(bonus -> bonus.getMilestoneSet().getId())
                .containsExactly(anyScore.getMilestoneSet().getId());
        assertThat(itemLinkRepository.findAll()).extracting(UserItemLink::getId)
                .containsExactlyInAnyOrder(kept, listed, offered, levelOne);
        assertThat(userRepository.findTotalXpById(PLAYER)).contains(5_000.0 + 100 + 500);
        assertThat(scoreRepository.findIdsByUserAndDifficulty(PLAYER, wrongMap.getId())).isEmpty();
    }

    @Test
    void voidsTheMissionsTheScoreCompleted() {
        UUID byThePlay = mission(SET_AT);
        UUID byItsXp = mission(wrongScore.getCreatedAt().plusSeconds(3));
        UUID before = mission(SET_AT.minusSeconds(3600));
        UUID after = mission(wrongScore.getCreatedAt().plus(Duration.ofMinutes(5)));
        item(ItemSource.mission, byThePlay, false);
        UUID kept = item(ItemSource.mission, before, false);

        remove();

        assertThat(missionRepository.findAllById(List.of(byThePlay, byItsXp)))
                .extracting(UserMission::getStatus).containsOnly(MissionStatus.voided);
        assertThat(missionRepository.findAllById(List.of(before, after)))
                .extracting(UserMission::getStatus).containsOnly(MissionStatus.completed);
        assertThat(itemLinkRepository.findAll()).extracting(UserItemLink::getId).containsExactly(kept);
    }

    private void remove() {
        entityManager.flush();
        entityManager.clear();
        revocationService.revokeUnmet(PLAYER, deletionService.delete(PLAYER, wrongMap.getId()));
        levelUpAwardService.rebuildXpAfterLoss(PLAYER);
        entityManager.flush();
        entityManager.clear();
    }

    private MapDifficulty difficulty() {
        Category category = entityManager
                .createQuery("SELECT c FROM Category c WHERE c.code = 'tech_acc' AND c.active = true", Category.class)
                .getSingleResult();
        Map map = Map.builder().songName("Song").songAuthor("Author").songHash("hash-" + UUID.randomUUID())
                .mapAuthor("Mapper").build();
        entityManager.persist(map);
        MapDifficulty difficulty = MapDifficulty.builder().map(map).category(category)
                .difficulty(Difficulty.EXPERT_PLUS).characteristic("Standard").status(MapDifficultyStatus.RANKED)
                .maxScore(1_000_000).build();
        entityManager.persist(difficulty);
        return difficulty;
    }

    private Score score(MapDifficulty difficulty, double ap, double xp, Instant timeSet) {
        Score score = Score.builder().user(player).mapDifficulty(difficulty).score(990_000).scoreNoMods(990_000)
                .rank(1).rankWhenSet(1).ap(ap).weightedAp(ap).xpGained(xp).timeSet(timeSet).active(true).build();
        entityManager.persist(score);
        return score;
    }

    private Milestone milestone(String function, String column, double target) {
        MilestoneSet set = MilestoneSet.builder().title("Set " + UUID.randomUUID()).setBonusXp(500.0).build();
        entityManager.persist(set);
        Milestone milestone = Milestone.builder().milestoneSet(set).title(function).type("milestone")
                .status(MilestoneStatus.ACTIVE).xp(100.0).targetValue(target).active(true)
                .querySpec(new MilestoneQuerySpec(new SelectSpec(function, column), "scores", List.of())).build();
        entityManager.persist(milestone);
        return milestone;
    }

    private void complete(Milestone milestone) {
        entityManager.persist(UserMilestoneLink.builder().user(player).milestone(milestone)
                .achievedWithScore(wrongScore).completed(true).completedAt(SET_AT).build());
    }

    private void claimSetBonus(MilestoneSet set) {
        entityManager.persist(UserMilestoneSetBonus.builder().user(player).milestoneSet(set)
                .claimedAt(SET_AT.plusSeconds(2)).build());
    }

    private UUID item(ItemSource source, Object sourceId, boolean escrowed) {
        UserItemLink link = UserItemLink.builder().user(player).item(badge).source(source)
                .sourceId(sourceId.toString()).escrowed(escrowed).build();
        entityManager.persist(link);
        return link.getId();
    }

    private void offerInTrade(UUID linkId) {
        User friend = User.builder().id(PLAYER + 1).name("Friend").country("BR").build();
        entityManager.persist(friend);
        UserItemTrade trade = UserItemTrade.builder().fromUser(player).toUser(friend).build();
        entityManager.persist(trade);
        entityManager.persist(UserItemTradeItem.builder().trade(trade).side(TradeItemSide.offered)
                .userItemLink(entityManager.find(UserItemLink.class, linkId)).build());
    }

    private UUID mission(Instant completedAt) {
        MissionTemplate template = MissionTemplate.builder().code("removal_" + UUID.randomUUID()).name("Removal")
                .description("Removal").type(MissionType.XP_IN_WINDOW).pool(MissionPool.daily).build();
        entityManager.persist(template);
        UserMission mission = UserMission.builder().user(player).template(template).pool(MissionPool.daily)
                .status(MissionStatus.completed).completedAt(completedAt).expiresAt(SET_AT.plus(2, ChronoUnit.DAYS))
                .build();
        entityManager.persist(mission);
        return mission.getId();
    }
}
