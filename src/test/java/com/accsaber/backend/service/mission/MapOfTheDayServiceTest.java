package com.accsaber.backend.service.mission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;

import com.accsaber.backend.PostgresQueryTest;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.response.mission.MapOfTheDayResponse;
import com.accsaber.backend.model.dto.response.mission.MapOfTheDayScoreResponse;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.clan.Clan;
import com.accsaber.backend.model.entity.clan.ClanMember;
import com.accsaber.backend.model.entity.map.Difficulty;
import com.accsaber.backend.model.entity.map.Map;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapDifficultyStatus;
import com.accsaber.backend.model.entity.mission.MapOfTheDay;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionStatus;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.score.Score;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.model.event.SharedMissionCompletedEvent;
import com.accsaber.backend.repository.CategoryRepository;
import com.accsaber.backend.repository.map.MapDifficultyRepository;
import com.accsaber.backend.repository.mission.MapOfTheDayRepository;
import com.accsaber.backend.repository.mission.MissionContributionRepository;
import com.accsaber.backend.repository.mission.MissionTemplateRepository;
import com.accsaber.backend.repository.mission.UserMissionRepository;
import com.accsaber.backend.repository.user.UserRepository;

import jakarta.persistence.EntityManager;

class MapOfTheDayServiceTest extends PostgresQueryTest {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);

    @Autowired
    private EntityManager entityManager;
    @Autowired
    private MapOfTheDayRepository mapOfTheDayRepository;
    @Autowired
    private UserMissionRepository userMissionRepository;
    @Autowired
    private MissionTemplateRepository templateRepository;
    @Autowired
    private MissionContributionRepository contributionRepository;
    @Autowired
    private MapDifficultyRepository mapDifficultyRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private CategoryRepository categoryRepository;

    private final MissionRolloverService rollover = new MissionRolloverService();
    private final LocalDate today = rollover.dayOf(NOW);
    private final List<Object> published = new ArrayList<>();
    private final List<User> players = new ArrayList<>();
    private MapOfTheDayService service;
    private MapOfTheDayQueryService queryService;

    @BeforeEach
    void seed() {
        service = new MapOfTheDayService(mapOfTheDayRepository, userMissionRepository, templateRepository,
                mapDifficultyRepository, new MissionRowFactory(userRepository, categoryRepository,
                        mapDifficultyRepository), rollover, published::add);
        queryService = new MapOfTheDayQueryService(mapOfTheDayRepository, contributionRepository, rollover);
        for (long id = 1; id <= 10; id++) {
            User player = User.builder().id(id).name("Player " + id).country("ES").build();
            entityManager.persist(player);
            players.add(player);
        }
    }

    @Test
    void theCategoryThatWaitedLongestIsNextAndRecentMapsStayOut() {
        MapDifficulty trueAcc = playedMap("true_acc");
        MapDifficulty shownYesterday = playedMap("standard_acc");
        MapDifficulty techLastWeek = playedMap("tech_acc");
        MapDifficulty tech = playedMap("tech_acc");
        MapDifficulty unpopular = map("tech_acc");
        players.subList(0, 9).forEach(player -> score(player, unpopular, 900_000, NOW));
        past(1, shownYesterday);
        past(2, trueAcc);
        past(7, techLastWeek);

        for (int roll = 0; roll < 5; roll++) {
            assertThat(pick(180)).isIn(tech.getId(), techLastWeek.getId());
        }
        past(1, techLastWeek);
        past(2, shownYesterday);
        past(3, trueAcc);
        assertThat(pick(180)).isEqualTo(trueAcc.getId());
    }

    @Test
    void aMapFromYesterdayLosesToOneThatWasNeverPicked() {
        MapDifficulty yesterday = playedMap("tech_acc");
        MapDifficulty fresh = playedMap("tech_acc");
        past(1, yesterday);

        int freshPicks = 0;
        for (int roll = 0; roll < 20; roll++) {
            freshPicks += pick(180).equals(fresh.getId()) ? 1 : 0;
        }

        assertThat(freshPicks).isGreaterThanOrEqualTo(19);
    }

    @ParameterizedTest(name = "{0} players -> {1} XP")
    @CsvSource({ "1, 60", "94, 990", "95, 1000", "135, 1000" })
    void closingADayPaysEveryPlayerTenMoreXpThanTheLastUpToTheCap(int playersThatDay, int xp) {
        UserMission ended = endedYesterday(playersThatDay);
        MapDifficulty next = playedMap("tech_acc");

        service.rollOver();
        entityManager.flush();
        entityManager.clear();

        UserMission closed = userMissionRepository.findById(ended.getId()).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(MissionStatus.completed);
        assertThat(closed.getXpReward()).isEqualTo(xp);
        assertThat(published).containsExactly(new SharedMissionCompletedEvent(ended.getId()));
        MapOfTheDayResponse opened = queryService.today(null);
        assertThat(opened.map().getId()).isEqualTo(next.getId());
        assertThat(opened.xp()).isEqualTo(50);
        assertThat(Math.min(opened.maxXp(), opened.baseXp() + opened.xpPerPlayer() * playersThatDay)).isEqualTo(xp);
        assertThat(opened.endsAt()).isEqualTo(rollover.nextRollover(MissionPool.daily, NOW));
        assertThat(queryService.history(null, PageRequest.of(0, 5)).getContent()).singleElement()
                .satisfies(day -> assertThat(day.xp()).isEqualTo(xp));
    }

    @Test
    void aDayNobodyPlayedExpiresAndPaysNothing() {
        UserMission ended = endedYesterday(0);

        service.rollOver();

        assertThat(ended.getStatus()).isEqualTo(MissionStatus.expired);
        assertThat(published).isEmpty();
    }

    @Test
    void rollingOverTwiceKeepsTheSameMap() {
        playedMap("tech_acc");
        playedMap("tech_acc");
        service.rollOver();
        UUID first = queryService.today(null).map().getId();

        service.rollOver();

        assertThat(queryService.today(null).map().getId()).isEqualTo(first);
    }

    @Test
    void aScheduledMapWinsOverTheRandomPickUnlessItWasUnranked() {
        MapDifficulty random = playedMap("tech_acc");
        MapDifficulty scheduled = map("true_acc");
        mapOfTheDayRepository.save(MapOfTheDay.builder().day(today).mapDifficulty(scheduled).build());

        scheduled.setStatus(MapDifficultyStatus.QUEUE);
        assertThat(openedMapId()).isEqualTo(random.getId());

        entityManager.createNativeQuery("UPDATE maps_of_the_day SET map_difficulty_id = ?1, user_mission_id = NULL")
                .setParameter(1, scheduled.getId()).executeUpdate();
        entityManager.createNativeQuery("DELETE FROM user_missions").executeUpdate();
        entityManager.clear();
        entityManager.find(MapDifficulty.class, scheduled.getId()).setStatus(MapDifficultyStatus.RANKED);
        assertThat(openedMapId()).isEqualTo(scheduled.getId());
    }

    @Test
    void onlyComingDaysAndRankedMapsCanBeSet() {
        MapDifficulty ranked = map("tech_acc");
        MapDifficulty queued = map("tech_acc");
        queued.setStatus(MapDifficultyStatus.QUEUE);
        entityManager.flush();

        service.schedule(today.plusDays(1), ranked.getId());

        assertThat(queryService.upcoming()).singleElement()
                .satisfies(day -> assertThat(day.map().getId()).isEqualTo(ranked.getId()));
        assertThatThrownBy(() -> service.schedule(today, ranked.getId())).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> service.schedule(today.plusDays(1), queued.getId()))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void theLeaderboardTakesTheBestPlayOfTheDayFromPeopleWhoFinishedIt() {
        MapDifficulty map = playedMap("tech_acc");
        service.rollOver();
        entityManager.flush();
        UserMission mission = mapOfTheDayRepository.findByDayAndMissionIsNotNull(today).orElseThrow().getMission();
        Instant later = mission.getAssignedAt().plusSeconds(1);
        score(players.get(0), map, 950_000, later);
        score(players.get(0), map, 940_000, later.plusSeconds(1));
        score(players.get(1), map, 970_000, later);
        score(players.get(2), map, 990_000, later).setPartial(true);
        score(players.get(3), map, 999_000, later);
        players.subList(0, 3).forEach(player -> finish(mission, player));

        assertThat(queryService.leaderboard(today, PageRequest.of(0, 1)).getTotalElements()).isEqualTo(2);
        assertThat(queryService.leaderboard(today, PageRequest.of(0, 10)).getContent())
                .extracting(MapOfTheDayScoreResponse::rank, entry -> entry.player().id(),
                        MapOfTheDayScoreResponse::score)
                .containsExactly(tuple(1L, "2", 970_000),
                        tuple(2L, "1", 950_000));
        assertThat(queryService.today(1L).finished()).isTrue();
        assertThat(queryService.today(4L).finished()).isFalse();
    }

    @Test
    void clanTurnoutIsTheBestSingleDayAndNeverGoesDown() {
        Clan clan = Clan.builder().name("Night Owls").tag("NOW").slug("night-owls").build();
        entityManager.persist(clan);
        players.subList(0, 3).forEach(player -> entityManager.persist(
                ClanMember.builder().clan(clan).user(player).build()));
        MissionTemplate template = entityManager.createQuery(
                "SELECT t FROM MissionTemplate t WHERE t.code = 'clan_map_of_the_day'", MissionTemplate.class)
                .getSingleResult();
        UserMission turnout = UserMission.builder().template(template).pool(MissionPool.clan).clan(clan)
                .targetCount(3).expiresAt(NOW.plus(3, ChronoUnit.DAYS)).build();
        entityManager.persist(turnout);
        UserMission first = endedYesterday(0);
        finish(first, players.get(0));
        finish(first, players.get(1));
        finish(first, players.get(5));
        assertThat(turnoutAfter(turnout, first)).isEqualTo(2);

        service.rollOver();
        playedMap("tech_acc");
        service.rollOver();
        UserMission second = mapOfTheDayRepository.findByDayAndMissionIsNotNull(today).orElseThrow().getMission();
        finish(second, players.get(2));
        assertThat(turnoutAfter(turnout, second)).isEqualTo(2);
        assertThat(userMissionRepository.claimSharedCompletion(turnout.getId(), NOW)).isZero();
        finish(second, players.get(0));
        finish(second, players.get(1));
        assertThat(turnoutAfter(turnout, second)).isEqualTo(3);
        assertThat(userMissionRepository.claimSharedCompletion(turnout.getId(), NOW)).isEqualTo(1);
    }

    @Test
    void theCommunityListAndTheExpirySweepLeaveItAlone() {
        UserMission ended = endedYesterday(3);

        assertThat(userMissionRepository.findCommunity(null, false)).isEmpty();
        assertThat(userMissionRepository.expireOutOfWindowMissions(Instant.now())).isZero();
        assertThat(userMissionRepository.findActiveSharedFor(1L)).extracting(UserMission::getId)
                .containsExactly(ended.getId());
    }

    private UUID pick(int repeatDays) {
        entityManager.flush();
        return mapOfTheDayRepository.pickMap(today, NOW.minus(30, ChronoUnit.DAYS), 10, repeatDays).orElseThrow();
    }

    private UUID openedMapId() {
        entityManager.flush();
        entityManager.clear();
        service.rollOver();
        entityManager.flush();
        return queryService.today(null).map().getId();
    }

    private UserMission endedYesterday(int playersThatDay) {
        UserMission mission = UserMission.builder().template(templateRepository.findActiveMapOfTheDay().orElseThrow())
                .pool(MissionPool.community).progressCount(playersThatDay).xpReward(50)
                .expiresAt(NOW.minusSeconds(5)).build();
        entityManager.persist(mission);
        MapOfTheDay entry = past(1, map("true_acc"));
        entry.setMission(mission);
        entityManager.flush();
        return mission;
    }

    private MapOfTheDay past(int daysAgo, MapDifficulty map) {
        return mapOfTheDayRepository.save(
                MapOfTheDay.builder().day(today.minusDays(daysAgo)).mapDifficulty(map).build());
    }

    private void finish(UserMission mission, User player) {
        entityManager.flush();
        contributionRepository.acceptContribution(mission.getId(), player.getId(), 1, 1.0, NOW);
    }

    private int turnoutAfter(UserMission turnout, UserMission mapOfTheDay) {
        userMissionRepository.raiseToClanTurnout(turnout.getId(), mapOfTheDay.getId());
        entityManager.refresh(turnout);
        return turnout.getProgressCount();
    }

    private MapDifficulty playedMap(String categoryCode) {
        MapDifficulty map = map(categoryCode);
        players.forEach(player -> score(player, map, 900_000, NOW.minus(3, ChronoUnit.DAYS)));
        entityManager.flush();
        return map;
    }

    private Score score(User player, MapDifficulty map, int value, Instant timeSet) {
        Score score = Score.builder().user(player).mapDifficulty(map).score(value).scoreNoMods(value).rank(1)
                .rankWhenSet(1).ap(500.0).weightedAp(500.0).active(false).timeSet(timeSet).build();
        entityManager.persist(score);
        return score;
    }

    private MapDifficulty map(String categoryCode) {
        Category category = entityManager.createQuery(
                "SELECT c FROM Category c WHERE c.code = :code AND c.active = true", Category.class)
                .setParameter("code", categoryCode).getSingleResult();
        Map map = Map.builder().songName("Song").songAuthor("Artist").songHash(UUID.randomUUID().toString())
                .mapAuthor("Mapper").beatsaverCode("1a").build();
        entityManager.persist(map);
        MapDifficulty difficulty = MapDifficulty.builder().map(map).category(category).difficulty(Difficulty.EXPERT)
                .characteristic("Standard").status(MapDifficultyStatus.RANKED).maxScore(1_000_000).build();
        entityManager.persist(difficulty);
        return difficulty;
    }
}
