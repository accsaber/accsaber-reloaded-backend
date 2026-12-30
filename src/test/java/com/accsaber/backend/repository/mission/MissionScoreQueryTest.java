package com.accsaber.backend.repository.mission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;

import com.accsaber.backend.PostgresQueryTest;
import com.accsaber.backend.model.dto.MissionNoteTarget;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.clan.Clan;
import com.accsaber.backend.model.entity.clan.ClanLeaveReason;
import com.accsaber.backend.model.entity.clan.ClanMember;
import com.accsaber.backend.model.entity.map.Difficulty;
import com.accsaber.backend.model.entity.map.Map;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapDifficultyStatus;
import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionSection;
import com.accsaber.backend.model.entity.mission.MissionStatus;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.score.Score;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.model.entity.user.UserCategorySkill;
import com.accsaber.backend.model.entity.user.UserCategoryStatistics;
import com.accsaber.backend.repository.mission.UserMissionRepository.MissionCycle;
import com.accsaber.backend.repository.score.ScoreRepository;
import com.accsaber.backend.repository.score.ScoreRepository.PassCount;
import com.accsaber.backend.repository.score.ScoreRepository.PlayedRank;
import com.accsaber.backend.repository.score.ScoreRepository.ScoreCycle;
import com.accsaber.backend.repository.user.UserCategorySkillRepository;
import com.accsaber.backend.util.pattern.ChartPattern;

import jakarta.persistence.EntityManager;

class MissionScoreQueryTest extends PostgresQueryTest {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);
    private static final PageRequest PAGE = PageRequest.of(0, 25);

    @Autowired
    private EntityManager entityManager;
    @Autowired
    private ScoreRepository scoreRepository;
    @Autowired
    private UserCategorySkillRepository skillRepository;
    @Autowired
    private UserMissionRepository missionRepository;

    private Category category;
    private User player;

    @BeforeEach
    void seed() {
        category = entityManager.createQuery(
                "SELECT c FROM Category c WHERE c.code = 'true_acc' AND c.active = true", Category.class)
                .getSingleResult();
        player = user(1L, 50.0);
    }

    @Test
    void seededTemplatesReadTheirSettings() {
        List<MissionTemplate> active = entityManager.createQuery(
                "SELECT t FROM MissionTemplate t WHERE t.active = true", MissionTemplate.class).getResultList();

        assertThat(active).filteredOn(t -> t.getCode().equals("weekly_stale_pb")).singleElement()
                .satisfies(t -> assertThat(t.getEventTargets().days()).isEqualTo(14));
        assertThat(active).filteredOn(t -> t.getCode().equals("weekly_worst_section")).singleElement()
                .satisfies(t -> assertThat(t.getEventTargets().section()).isEqualTo(MissionSection.worst));
        assertThat(active).filteredOn(t -> t.getCode().equals("clan_missions_pooled")).singleElement()
                .satisfies(t -> assertThat(t.getEventTargets().count()).isEqualTo(10));
        assertThat(active).filteredOn(t -> t.getCode().equals("daily_pass_clanmate")).singleElement()
                .satisfies(t -> assertThat(t.getEventTargets().clanmate()).isTrue());
    }

    @ParameterizedTest(name = "{0} {1} days ago at {2} AP -> {3}")
    @CsvSource(nullValues = "-", value = {
            "-, 10, 500, true",
            "Score improved, 10, 500, true",
            "-, 40, 950, false",
            "Worse score, 10, 950, false",
            "Worse score, 1, 950, true",
            "Worse score, 1, 899, false",
            "Partial attempt, 1, 500, false",
            "Campaign attempt, 1, 950, false"
    })
    void aMapIsUsedUpByARecentPbOrAnAlreadyCreditedPlay(String reason, int daysAgo, double ap, boolean usedUp) {
        MapDifficulty map = map();
        Score earlier = score(player, map, 900_000, ap, daysAgo, reason == null);
        earlier.setSupersedesReason(reason);
        Score latest = score(player, map, 900_000, 950, 0, false);
        latest.setSupersedesReason("Worse score");
        flush();

        assertThat(scoreRepository.hasPbOrQualifyingPlaySince(player.getId(), map.getId(), latest.getId(),
                latest.getTimeSet(), NOW.minus(30, ChronoUnit.DAYS), NOW.minus(2, ChronoUnit.DAYS), 900.0))
                .isEqualTo(usedUp);
    }

    @ParameterizedTest(name = "{0} {1} days ago -> {2}")
    @CsvSource(nullValues = "-", value = { "-, 40, true", "Score improved, 40, true", "-, 20, false",
            "Worse score, 40, false", "Partial attempt, 40, false", "Campaign attempt, 40, false" })
    void onlyAPbFromBeforeTheLimitMakesAMapOld(String reason, int daysAgo, boolean old) {
        MapDifficulty map = map();
        score(player, map, 900_000, 950, daysAgo, reason == null).setSupersedesReason(reason);
        flush();

        assertThat(scoreRepository.hasPbBefore(player.getId(), map.getId(), NOW.minus(30, ChronoUnit.DAYS)))
                .isEqualTo(old);
    }

    @ParameterizedTest(name = "PB {0} -> {1} against 950000: {2}")
    @CsvSource(nullValues = "-", value = { "-, 960000, true", "940000, 960000, true", "955000, 960000, false",
            "940000, 950000, false" })
    void passingAPlayerOnlyCountsOnThePbThatGoesOverThem(Integer before, int after, boolean passes) {
        MapDifficulty map = map();
        User rival = user(2L, 52.0);
        score(rival, map, 950_000, 900, 5, true);
        Score previous = before == null ? null : score(player, map, before, 800, 3, false);
        Score pb = score(player, map, after, 910, 0, true);
        pb.setSupersedes(previous);
        flush();

        assertThat(scoreRepository.passesAnyPlayer(pb.getId(), List.of(player.getId(), rival.getId())))
                .isEqualTo(passes);
        assertThat(scoreRepository.passesAnyPlayer(pb.getId(), List.of())).isFalse();
    }

    @ParameterizedTest(name = "{0} {1} days ago, still in the clan: {2} -> {3}")
    @CsvSource(nullValues = "-", value = { "-, 10, true, true", "Worse score, 10, true, true", "-, 15, true, false",
            "-, 10, false, false", "Partial attempt, 10, true, false", "Campaign attempt, 10, true, false" })
    void aMapCountsForTheClanUntilAMemberSetsAScoreOnIt(String reason, int daysAgo, boolean member, boolean played) {
        Clan clan = Clan.builder().name("Night Owls").tag("NOW").slug("night-owls").build();
        entityManager.persist(clan);
        User clanmate = user(2L, 50.0);
        entityManager.persist(ClanMember.builder().clan(clan).user(player).build());
        entityManager.persist(ClanMember.builder().clan(clan).user(clanmate).leftAt(member ? null : NOW)
                .leaveReason(member ? null : ClanLeaveReason.left).build());
        MapDifficulty map = map();
        Score earlier = score(clanmate, map, 900_000, 800, daysAgo, reason == null);
        earlier.setSupersedesReason(reason);
        Score latest = score(player, map, 900_000, 800, 0, true);
        entityManager.flush();
        entityManager.createNativeQuery("UPDATE scores SET created_at = created_at - interval '1 second' WHERE id = ?1")
                .setParameter(1, earlier.getId()).executeUpdate();
        entityManager.clear();
        Instant since = NOW.minus(14, ChronoUnit.DAYS);

        assertThat(scoreRepository.hasEarlierClanScoreOnMap(latest.getId(), clan.getId(), since)).isEqualTo(played);
        assertThat(scoreRepository.hasEarlierClanScoreOnMap(earlier.getId(), clan.getId(), since)).isFalse();
    }

    @Test
    void nearestPlayersStayInReachAndCanBeLimitedToClanmates() {
        user(2L, 58.0);
        user(3L, 47.0);
        user(4L, 58.1);
        user(5L, 50.0).setBanned(true);
        flush();

        assertThat(nearest(false, List.of())).containsExactly(3L, 2L);
        assertThat(nearest(true, List.of(2L, 4L))).containsExactly(2L);
        assertThat(nearest(true, List.of())).isEmpty();
    }

    @Test
    void onlyPlayersAheadOnEnoughSharedMapsAreOffered() {
        User ahead = user(2L, 50.0);
        User barely = user(3L, 50.0);
        for (int i = 0; i < 2; i++) {
            MapDifficulty map = map();
            score(player, map, 900_000, 800, 9, true);
            score(ahead, map, 950_000, 850, 9, true);
            score(barely, map, i == 0 ? 950_000 : 900_000, 850, 9, true);
        }
        score(barely, map(), 950_000, 850, 9, true);
        flush();

        assertThat(scoreRepository.findPlayersAheadOnMaps(player.getId(), category.getId(), List.of(2L, 3L), 2))
                .extracting(User::getId).containsExactly(2L);
    }

    @Test
    void recentPassesAreOnlyTheOnesThatWentOverYouInTheWindow() {
        MapDifficulty passed = map();
        score(player, passed, 900_000, 800, 30, true);
        score(user(2L, 52.0), passed, 910_000, 820, 2, true);
        score(user(3L, 52.0), passed, 920_000, 830, 9, true);
        score(user(4L, 70.0), passed, 930_000, 840, 2, true);
        User alreadyAhead = user(5L, 52.0);
        Score old = score(alreadyAhead, passed, 905_000, 810, 20, false);
        score(alreadyAhead, passed, 940_000, 850, 1, true).setSupersedes(old);
        MapDifficulty playedLater = map();
        score(player, playedLater, 900_000, 800, 1, true);
        score(user(6L, 52.0), playedLater, 910_000, 820, 2, true);
        flush();

        List<Object[]> passes = scoreRepository.findRecentPassesOnUser(player.getId(), category.getId(),
                NOW.minus(7, ChronoUnit.DAYS), 50.0, 8.0, PAGE);

        assertThat(passes).singleElement().satisfies(row -> {
            assertThat(((Score) row[0]).getUser().getId()).isEqualTo(2L);
            assertThat(row[1]).isEqualTo(800.0);
        });
    }

    @Test
    void cyclesCountEveryPlayOnceAndLeaveTheCurrentOneOut() {
        Instant until = NOW.minus(12, ChronoUnit.HOURS);
        MapDifficulty map = map();
        score(player, map, 900_000, 800, 1, false).setXpGained(100.0);
        Score reweighted = score(player, map, 900_000, 810, 1, true);
        reweighted.setSupersedesReason("Complexity reweight");
        reweighted.setXpGained(0.0);
        Score worse = score(player, map(), 890_000, 790, 1, false);
        worse.setSupersedesReason("Worse score");
        worse.setXpGained(25.0);
        score(player, map(), 900_000, 0, 1, false).setSupersedesReason("Campaign attempt");
        score(player, map(), 900_000, 800, 3, true).setXpGained(40.0);
        score(player, map(), 900_000, 800, 0, true);
        score(player, map(), 900_000, 800, 40, true);
        flush();

        assertThat(scoreRepository.findCycles(List.of(player.getId()), null, until.minus(30, ChronoUnit.DAYS), until,
                86_400)).extracting(ScoreCycle::getPlays, ScoreCycle::getPbs, ScoreCycle::getXp)
                .containsExactlyInAnyOrder(tuple(2L, 1L, 125.0), tuple(1L, 1L, 40.0));
        assertThat(scoreRepository.findCycles(List.of(player.getId()), category.getId(),
                until.minus(28, ChronoUnit.DAYS), until, 604_800)).extracting(ScoreCycle::getPlays)
                .containsExactly(3L);
        assertThat(scoreRepository.findCycles(List.of(player.getId()), UUID.randomUUID(),
                until.minus(30, ChronoUnit.DAYS), until, 86_400)).isEmpty();
    }

    @Test
    void aClansWeekAddsUpItsMembersAndCountsWhoGotAPb() {
        User clanmate = user(2L, 50.0);
        User lurker = user(3L, 50.0);
        MapDifficulty map = map();
        score(player, map, 900_000, 800, 1, true);
        score(clanmate, map, 910_000, 810, 1, true);
        score(clanmate, map(), 910_000, 810, 2, true);
        score(lurker, map, 700_000, 400, 1, false).setSupersedesReason("Worse score");
        flush();

        assertThat(scoreRepository.findCycles(List.of(1L, 2L, 3L), null, NOW.minus(28, ChronoUnit.DAYS), NOW, 604_800))
                .extracting(ScoreCycle::getPlays, ScoreCycle::getPbs, ScoreCycle::getPlayers)
                .containsExactly(tuple(4L, 3L, 2L));
    }

    @Test
    void untouchedMapsAreTheOnesNobodyPlayedOrThatYouHadNotPbdInAWhile() {
        User clanmate = user(2L, 50.0);
        MapDifficulty shared = map();
        MapDifficulty returning = map();
        score(player, shared, 900_000, 800, 5, true);
        score(clanmate, shared, 910_000, 810, 3, true);
        score(player, returning, 900_000, 800, 40, false);
        score(player, returning, 890_000, 790, 4, false).setSupersedesReason("Worse score");
        score(player, returning, 920_000, 820, 2, true);
        score(player, map(), 900_000, 0, 1, false).setSupersedesReason("Partial attempt");
        flush();
        Instant since = NOW.minus(28, ChronoUnit.DAYS);

        assertThat(scoreRepository.findWeeklyUntouchedMaps(List.of(1L, 2L), false, 14, since, NOW))
                .containsExactly(2L);
        assertThat(scoreRepository.findWeeklyUntouchedMaps(List.of(1L, 2L), true, 14, since, NOW))
                .containsExactly(3L);
        assertThat(scoreRepository.findWeeklyUntouchedMaps(List.of(1L, 2L), true, 60, since, NOW))
                .containsExactly(2L);
    }

    @Test
    void weeklyStreaksAreTheNthLongestOfEachWeekAndZeroWhenYouSetLess() {
        score(player, map(), 900_000, 800, 1, true).setStreak115(12);
        score(player, map(), 900_000, 800, 2, false).setStreak115(9);
        score(player, map(), 900_000, 800, 3, true).setStreak115(4);
        score(player, map(), 900_000, 800, 10, true).setStreak115(15);
        score(player, map(), 900_000, 800, 11, true);
        flush();
        Instant since = NOW.minus(84, ChronoUnit.DAYS);

        assertThat(scoreRepository.findWeeklyStreaks(player.getId(), category.getId(), since, 1))
                .containsExactly(15, 12);
        assertThat(scoreRepository.findWeeklyStreaks(player.getId(), category.getId(), since, 2))
                .containsExactly(9, 0);
    }

    @ParameterizedTest(name = "in {0} of your weeks -> {1}")
    @CsvSource(nullValues = "-", value = { "0.75, -", "0.5, 1", "0.05, 2" })
    void usualPassesAreHowManyMapsYouPassSomeoneOnInThatShareOfYourWeeks(double share, Integer maps) {
        User rival = user(2L, 50.0);
        for (int daysAgo : new int[] { 1, 2, 10 }) {
            MapDifficulty map = map();
            score(rival, map, 900_000, 800, 60, true);
            score(player, map, 910_000, 810, daysAgo, true);
        }
        for (int daysAgo : new int[] { 17, 24 }) {
            MapDifficulty map = map();
            score(rival, map, 920_000, 820, 60, true);
            score(player, map, 910_000, 810, daysAgo, true);
        }
        MapDifficulty theirsIsNewer = map();
        score(player, theirsIsNewer, 910_000, 810, 3, true);
        score(rival, theirsIsNewer, 900_000, 800, 2, true);
        flush();
        Instant since = NOW.minus(84, ChronoUnit.DAYS);

        assertThat(scoreRepository.findUsualPasses(player.getId(), category.getId(), List.of(2L), since, 604_800, 3,
                share)).extracting(PassCount::getMaps).isEqualTo(maps == null ? List.of() : List.of(maps));
        assertThat(scoreRepository.findUsualPasses(player.getId(), category.getId(), List.of(2L), since, 604_800, 5,
                share)).isEmpty();
    }

    @Test
    void weeklyClearsLeaveClanMissionsOutAndOnlyCountDailiesAndWeeklies() {
        Clan clan = Clan.builder().name("Night Owls").tag("NOW").slug("night-owls").build();
        entityManager.persist(clan);
        cleared(MissionPool.daily, 100, 1);
        cleared(MissionPool.weekly, 200, 2);
        cleared(MissionPool.event, 50, 2);
        cleared(MissionPool.daily, 90, 9);
        UserMission shared = clear(MissionPool.clan, 150, 2).user(null).clan(clan).build();
        entityManager.persist(shared);
        entityManager.persist(clear(MissionPool.clan, 150, 2).clan(clan).parentMission(shared).build());
        flush();

        assertThat(missionRepository.findWeeklyClears(List.of(player.getId()), NOW.minus(28, ChronoUnit.DAYS), NOW))
                .extracting(MissionCycle::getClears, MissionCycle::getXp)
                .containsExactlyInAnyOrder(tuple(2L, 350.0), tuple(1L, 90.0));
    }

    private void cleared(MissionPool pool, int xp, int daysAgo) {
        entityManager.persist(clear(pool, xp, daysAgo).build());
    }

    private UserMission.UserMissionBuilder clear(MissionPool pool, int xp, int daysAgo) {
        MissionTemplate template = entityManager.createQuery(
                "SELECT t FROM MissionTemplate t WHERE t.code = 'weekly_worst_section'", MissionTemplate.class)
                .getSingleResult();
        return UserMission.builder().user(player).template(template).pool(pool).status(MissionStatus.completed)
                .completedAt(NOW.minus(daysAgo, ChronoUnit.DAYS)).xpReward(xp).assignedAt(NOW)
                .expiresAt(NOW.plusSeconds(60));
    }

    @Test
    void accGainsAreTheStepsBetweenYourPbsNewestFirst() {
        MapDifficulty map = map();
        Score first = score(player, map, 900_000, 700, 9, false);
        Score second = score(player, map, 920_000, 800, 5, false);
        second.setSupersedes(first);
        Score third = score(player, map, 925_000, 850, 2, false);
        third.setSupersedes(second);
        score(player, map, 925_000, 860, 2, true).setSupersedes(third);
        flush();

        assertThat(scoreRepository.findRecentPbAccGains(player.getId(), category.getId(), PAGE))
                .containsExactly(0.005, 0.02);
    }

    @Test
    void playedRanksNeverBeatTheRankYourPbHasNow() {
        MapDifficulty map = map();
        Score first = score(player, map, 900_000, 700, 80, false);
        first.setRank(30);
        Score better = score(player, map, 920_000, 800, 10, false);
        better.setRankWhenSet(8);
        better.setRank(12);
        better.setSupersedes(first);
        Score reweighted = score(player, map, 920_000, 780, 10, true);
        reweighted.setRankWhenSet(8);
        reweighted.setRank(15);
        reweighted.setSupersedes(better);
        score(player, map, 910_000, 750, 2, false).setSupersedesReason("Worse score");
        score(player, map(), 910_000, 750, 2, false).setSupersedesReason("Campaign attempt");
        score(player, map(), 900_000, 950, 90, true);
        flush();

        List<PlayedRank> played = scoreRepository.findPlayedRanks(player.getId(), category.getId(),
                NOW.minus(84, ChronoUnit.DAYS));

        assertThat(played).extracting(PlayedRank::getWeek, PlayedRank::getRank, PlayedRank::getPreviousRank)
                .containsExactlyInAnyOrder(tuple(0, 15, null), tuple(10, 15, 30), tuple(10, null, 12),
                        tuple(11, null, null));
        assertThat(played).filteredOn(row -> row.isNewTop(10)).isEmpty();
    }

    @Test
    void mostPlayedMapCountsTopPlayersOnceAndOnlyTheirRecentPlays() {
        MapDifficulty classic = map();
        MapDifficulty current = map();
        ranked(player, 1);
        User second = ranked(user(2L, 50.0), 2);
        User third = ranked(user(3L, 50.0), 3);
        User outside = ranked(user(4L, 50.0), 401);
        for (User regular : List.of(player, second)) {
            score(regular, current, 900_000, 800, 1, true);
            score(regular, classic, 900_000, 800, 30, true);
        }
        score(third, classic, 900_000, 800, 1, true);
        score(third, classic, 890_000, 790, 2, false);
        score(third, classic, 880_000, 780, 3, false);
        score(outside, classic, 900_000, 800, 1, true);
        score(second, classic, 900_000, 0, 1, false).setSupersedesReason("Campaign attempt");
        flush();

        assertThat(scoreRepository.findMostPlayedMapId(category.getId(), 400, NOW.minus(7, ChronoUnit.DAYS)))
                .isEqualTo(current.getId());
        assertThat(scoreRepository.findMostPlayedMapId(category.getId(), 400, NOW.plusSeconds(60))).isNull();
    }

    @Test
    void leastPlayedMapIsTheOneTopPlayersLeftAloneTheLongest() {
        MapDifficulty busy = map();
        MapDifficulty forgotten = map();
        MapDifficulty justRanked = map();
        List.of(busy, forgotten).forEach(map -> map.setRankedAt(NOW.minus(400, ChronoUnit.DAYS)));
        justRanked.setRankedAt(NOW.minus(1, ChronoUnit.DAYS));
        ranked(player, 1);
        User outside = ranked(user(2L, 50.0), 401);
        score(player, busy, 900_000, 800, 60, true);
        score(player, busy, 890_000, 790, 3, false).setSupersedesReason("Worse score");
        score(player, forgotten, 900_000, 800, 30, true);
        score(player, forgotten, 900_000, 0, 1, false).setSupersedesReason("Campaign attempt");
        score(outside, forgotten, 900_000, 800, 1, true);
        score(player, justRanked, 900_000, 800, 80, true);
        flush();

        assertThat(scoreRepository.findLeastPlayedMapId(category.getId(), 400, NOW.minus(90, ChronoUnit.DAYS)))
                .isEqualTo(forgotten.getId());
    }

    @Test
    void shareOfScoresBelowApOnlyCountsYourActiveOnes() {
        MapDifficulty improved = map();
        score(player, improved, 900_000, 800, 5, true);
        score(player, improved, 890_000, 700, 9, false);
        score(player, map(), 900_000, 900, 5, true);
        score(player, map(), 900_000, 600, 5, true);
        score(player, map(), 900_000, 500, 5, true);
        score(user(2L, 50.0), improved, 800_000, 100, 5, true);
        flush();

        assertThat(scoreRepository.findShareOfScoresBelowAp(player.getId(), category.getId(), 800)).isEqualTo(0.5);
    }

    @Test
    void noteTargetsSurviveTheDatabaseAndTheirMissionsCanBeLocked() {
        MissionTemplate template = entityManager.createQuery(
                "SELECT t FROM MissionTemplate t WHERE t.code = 'weekly_worst_section'", MissionTemplate.class)
                .getSingleResult();
        MissionNoteTarget target = MissionNoteTarget.builder().from(30).to(50).pattern(ChartPattern.INNER_CROSSOVER)
                .cut(107).average(110.5).startsAt(30.5).endsAt(49.0).build();
        UserMission mission = UserMission.builder().user(player).template(template).pool(MissionPool.weekly)
                .category(category).band(MissionBand.hard).status(MissionStatus.active).xpReward(100)
                .noteTarget(target).assignedAt(NOW).expiresAt(NOW.plusSeconds(60)).build();
        entityManager.persist(mission);
        flush();

        assertThat(entityManager.find(UserMission.class, mission.getId()).getNoteTarget()).isEqualTo(target);
        assertThat(missionRepository.findActiveByUserForUpdate(player.getId(), List.of(MissionType.MIN_CUT_ON_MAP)))
                .extracting(UserMission::getId).containsExactly(mission.getId());
        assertThat(missionRepository.findActiveByUserForUpdate(player.getId(), List.of(MissionType.CUTS_115_N)))
                .isEmpty();
    }

    private User ranked(User user, int ranking) {
        Category overall = entityManager.createQuery("SELECT c FROM Category c WHERE c.code = 'overall'",
                Category.class).getSingleResult();
        entityManager.persist(UserCategoryStatistics.builder().user(user).category(overall).ranking(ranking).build());
        return user;
    }

    private List<Long> nearest(boolean clanmate, List<Long> clanmateIds) {
        return skillRepository.findNearestUserIds(category.getId(), player.getId(), 50.0, 8.0, clanmate, clanmateIds,
                PAGE);
    }

    private void flush() {
        entityManager.flush();
        entityManager.clear();
    }

    private User user(long id, double skillLevel) {
        User user = User.builder().id(id).name("Player " + id).country("ES").build();
        entityManager.persist(user);
        entityManager.persist(UserCategorySkill.builder().user(user).category(category).skillLevel(skillLevel)
                .activePlayers(1L).build());
        return user;
    }

    private Score score(User user, MapDifficulty map, int value, double ap, int daysAgo, boolean active) {
        Score score = Score.builder().user(user).mapDifficulty(map).score(value).scoreNoMods(value).rank(1)
                .rankWhenSet(1).ap(ap).weightedAp(ap).active(active).timeSet(NOW.minus(daysAgo, ChronoUnit.DAYS))
                .build();
        entityManager.persist(score);
        return score;
    }

    private MapDifficulty map() {
        String hash = UUID.randomUUID().toString();
        Map map = Map.builder().songName("Song").songAuthor("Artist").songHash(hash).mapAuthor("Mapper")
                .beatsaverCode("1a").build();
        entityManager.persist(map);
        MapDifficulty difficulty = MapDifficulty.builder().map(map).category(category).difficulty(Difficulty.EXPERT)
                .characteristic("Standard").status(MapDifficultyStatus.RANKED).maxScore(1_000_000).build();
        entityManager.persist(difficulty);
        return difficulty;
    }
}
