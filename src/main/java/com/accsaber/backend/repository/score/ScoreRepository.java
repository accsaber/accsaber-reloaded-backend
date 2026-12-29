package com.accsaber.backend.repository.score;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.accsaber.backend.model.dto.projection.SimulationScoreRow;
import com.accsaber.backend.model.entity.map.Difficulty;
import com.accsaber.backend.model.entity.map.MapDifficultyStatus;
import com.accsaber.backend.model.entity.score.Score;
import com.accsaber.backend.model.entity.user.User;

public interface ScoreRepository extends JpaRepository<Score, UUID> {

        @Query(value = "SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))", nativeQuery = true)
        Object acquireSubmitLock(@Param("key") String key);

        Optional<Score> findByUser_IdAndMapDifficulty_IdAndActiveTrue(Long userId, UUID mapDifficultyId);

        @Query("""
                        SELECT s FROM Score s
                        WHERE s.user.id = :userId
                          AND s.mapDifficulty.id = :mapDifficultyId
                          AND s.partial = :partial
                          AND ((:campaignAttempt = true AND s.supersedesReason = 'Campaign attempt')
                               OR (:campaignAttempt = false
                                   AND (s.supersedesReason IS NULL OR s.supersedesReason <> 'Campaign attempt')))
                          AND (s.createdAt >= :since OR (s.timeSet IS NOT NULL AND s.timeSet >= :since))
                          AND (s.scoreNoMods = :scoreNoMods
                               OR (s.timeSet IS NOT NULL AND s.timeSet BETWEEN :playFrom AND :playTo))
                        ORDER BY CASE WHEN s.scoreNoMods = :scoreNoMods THEN 0 ELSE 1 END,
                                 COALESCE(s.timeSet, s.createdAt) DESC
                        """)
        List<Score> findRecentMatchingPlay(
                        @Param("userId") Long userId,
                        @Param("mapDifficultyId") UUID mapDifficultyId,
                        @Param("scoreNoMods") Integer scoreNoMods,
                        @Param("partial") boolean partial,
                        @Param("campaignAttempt") boolean campaignAttempt,
                        @Param("since") Instant since,
                        @Param("playFrom") Instant playFrom,
                        @Param("playTo") Instant playTo,
                        Pageable pageable);

        @Query("""
                        SELECT s FROM Score s
                        JOIN FETCH s.mapDifficulty
                        WHERE s.user.id = :userId
                          AND s.mapDifficulty.id IN :mapDifficultyIds
                          AND s.partial = false
                          AND (s.mapDifficulty.maxScore IS NULL OR s.scoreNoMods <= s.mapDifficulty.maxScore)
                          AND COALESCE(s.timeSet, s.createdAt) >= :since
                        """)
        List<Score> findEligibleCampaignRows(
                        @Param("userId") Long userId,
                        @Param("mapDifficultyIds") Collection<UUID> mapDifficultyIds,
                        @Param("since") Instant since);

        @Query("""
                        SELECT s FROM Score s
                        JOIN FETCH s.user
                        JOIN FETCH s.mapDifficulty d
                        JOIN FETCH d.map m
                        JOIN FETCH d.category
                        WHERE s.user.id = :userId AND s.active = true
                        AND m.songHash = :songHash
                        AND d.difficulty = :difficulty
                        AND d.characteristic = :characteristic
                        AND d.active = true
                        """)
        Optional<Score> findActiveByUserAndSongHashAndDifficultyAndCharacteristic(
                        @Param("userId") Long userId,
                        @Param("songHash") String songHash,
                        @Param("difficulty") Difficulty difficulty,
                        @Param("characteristic") String characteristic);

        @Query("SELECT s FROM Score s JOIN FETCH s.user WHERE s.id = :id")
        Optional<Score> findByIdWithUser(@Param("id") UUID id);

        List<Score> findByUser_IdAndActiveTrue(Long userId);

        @Query("""
                        SELECT s FROM Score s
                        JOIN s.user u
                        WHERE s.mapDifficulty.id = :mapDifficultyId AND s.active = true
                        AND u.active = true AND u.banned = false
                        """)
        List<Score> findByMapDifficultyIdAndActiveTrueExcludingBanned(
                        @Param("mapDifficultyId") UUID mapDifficultyId);

        @Query("""
                        SELECT MAX(s.ap) FROM Score s
                        JOIN s.user u
                        WHERE s.mapDifficulty.category.id = :categoryId
                        AND s.active = true
                        AND u.active = true AND u.banned = false
                        """)
        Double findMaxApInCategory(@Param("categoryId") UUID categoryId);

        @Query("""
                        SELECT AVG(CASE WHEN s.ap < :ap THEN 1.0 ELSE 0.0 END) FROM Score s
                        WHERE s.user.id = :userId
                          AND s.mapDifficulty.category.id = :categoryId
                          AND s.active = true
                        """)
        double findShareOfScoresBelowAp(@Param("userId") Long userId, @Param("categoryId") UUID categoryId,
                        @Param("ap") double ap);

        @Query("""
                        SELECT MAX(s.weightedAp) FROM Score s
                        WHERE s.user.id = :userId
                          AND s.mapDifficulty.category.id = :categoryId
                          AND s.active = true
                        """)
        Double findMaxWeightedApByUserAndCategory(
                        @Param("userId") Long userId,
                        @Param("categoryId") UUID categoryId);

        @Query("""
                        SELECT s FROM Score s
                        JOIN FETCH s.mapDifficulty d
                        JOIN FETCH d.category c
                        LEFT JOIN FETCH c.scoreCurve
                        WHERE d.id = :mapDifficultyId AND s.active = true
                        """)
        List<Score> findByMapDifficultyIdAndActiveTrueWithCategory(@Param("mapDifficultyId") UUID mapDifficultyId);

        @Query("""
                        SELECT s.id FROM Score s
                        WHERE s.mapDifficulty.id = :mapDifficultyId AND s.active = true
                        """)
        List<UUID> findActiveIdsByMapDifficultyId(@Param("mapDifficultyId") UUID mapDifficultyId);

        @Query("""
                        SELECT s.mapDifficulty.id, s.mapDifficulty.map.songHash,
                               s.mapDifficulty.ssLeaderboardId, s.mapDifficulty.blLeaderboardId,
                               s.ap, s.score, s.mapDifficulty.maxScore, s.rank,
                               s.blScoreId, s.ssScoreId, s.timeSet,
                               s.mapDifficulty.map.songName, s.mapDifficulty.map.songSubName,
                               s.mapDifficulty.map.songAuthor,
                               s.mapDifficulty.map.coverUrl, s.mapDifficulty.map.cdnCoverUrl
                        FROM Score s
                        WHERE s.user.id = :userId AND s.active = true
                        ORDER BY s.ap DESC
                        """)
        List<Object[]> findActiveScoreSummariesByUser(@Param("userId") Long userId);

        @Query(value = """
                        SELECT s FROM Score s
                        JOIN FETCH s.user u
                        WHERE s.mapDifficulty.id = :mapDifficultyId AND s.active = true
                        AND u.active = true AND u.banned = false
                        AND (CAST(:country AS string) IS NULL OR u.country = CAST(:country AS string))
                        AND (CAST(:search AS string) IS NULL OR u.id IN (SELECT sn.userId FROM UserSearchName sn WHERE sn.searchName LIKE CONCAT('%', search_normalize(CAST(:search AS string)), '%')))
                        """, countQuery = """
                        SELECT COUNT(s) FROM Score s
                        JOIN s.user u
                        WHERE s.mapDifficulty.id = :mapDifficultyId AND s.active = true
                        AND u.active = true AND u.banned = false
                        AND (CAST(:country AS string) IS NULL OR u.country = CAST(:country AS string))
                        AND (CAST(:search AS string) IS NULL OR u.id IN (SELECT sn.userId FROM UserSearchName sn WHERE sn.searchName LIKE CONCAT('%', search_normalize(CAST(:search AS string)), '%')))
                        """)
        Page<Score> findLeaderboardByMapDifficulty(
                        @Param("mapDifficultyId") UUID mapDifficultyId,
                        @Param("country") String country,
                        @Param("search") String search,
                        Pageable pageable);

        @Query(value = """
                        SELECT s FROM Score s
                        JOIN FETCH s.user u
                        WHERE s.mapDifficulty.id = :mapDifficultyId AND s.active = true
                        AND u.active = true AND u.banned = false
                        AND u.id IN :userIds
                        AND (CAST(:country AS string) IS NULL OR u.country = CAST(:country AS string))
                        AND (CAST(:search AS string) IS NULL OR u.id IN (SELECT sn.userId FROM UserSearchName sn WHERE sn.searchName LIKE CONCAT('%', search_normalize(CAST(:search AS string)), '%')))
                        """, countQuery = """
                        SELECT COUNT(s) FROM Score s
                        JOIN s.user u
                        WHERE s.mapDifficulty.id = :mapDifficultyId AND s.active = true
                        AND u.active = true AND u.banned = false
                        AND u.id IN :userIds
                        AND (CAST(:country AS string) IS NULL OR u.country = CAST(:country AS string))
                        AND (CAST(:search AS string) IS NULL OR u.id IN (SELECT sn.userId FROM UserSearchName sn WHERE sn.searchName LIKE CONCAT('%', search_normalize(CAST(:search AS string)), '%')))
                        """)
        Page<Score> findByMapDifficultyIdAndActiveTrueWithUserFilteredByUserIds(
                        @Param("mapDifficultyId") UUID mapDifficultyId,
                        @Param("userIds") Collection<Long> userIds,
                        @Param("country") String country,
                        @Param("search") String search,
                        Pageable pageable);

        @Query("""
                        SELECT s FROM Score s
                        JOIN FETCH s.mapDifficulty d
                        WHERE s.user.id = :userId
                        AND d.category.id = :categoryId
                        AND s.active = true
                        ORDER BY s.ap DESC
                        """)
        List<Score> findActiveByUserAndCategoryOrderByApDesc(
                        @Param("userId") Long userId,
                        @Param("categoryId") UUID categoryId);

        @Query("""
                        SELECT s.ap FROM Score s
                        JOIN s.mapDifficulty d
                        WHERE s.user.id = :userId
                        AND d.category.id = :categoryId
                        AND s.active = true
                        ORDER BY s.ap DESC
                        """)
        List<Double> findActiveApsByUserAndCategoryOrderByApDesc(
                        @Param("userId") Long userId,
                        @Param("categoryId") UUID categoryId);

        @Query("""
                        SELECT MAX(s.ap) FROM Score s
                        JOIN s.user u
                        WHERE s.mapDifficulty.id = :mapDifficultyId
                          AND s.active = true
                          AND u.active = true AND u.banned = false
                        """)
        Double findMaxApByMapDifficulty(@Param("mapDifficultyId") UUID mapDifficultyId);

        @Query("""
                        SELECT s FROM Score s
                        JOIN FETCH s.mapDifficulty d
                        JOIN FETCH d.map
                        JOIN FETCH d.category
                        WHERE s.user.id = :userId
                          AND d.category.id = :categoryId
                          AND s.active = true
                          AND s.timeSet IS NOT NULL
                          AND s.timeSet < :before
                        ORDER BY s.timeSet ASC
                        """)
        List<Score> findActiveByUserAndCategoryOlderThan(
                        @Param("userId") Long userId,
                        @Param("categoryId") UUID categoryId,
                        @Param("before") Instant before);

        @Query("""
                        SELECT new com.accsaber.backend.model.dto.projection.SimulationScoreRow(
                            u.id, d.id, d.category.id, s.score, d.maxScore, s.ap)
                        FROM Score s
                        JOIN s.user u
                        JOIN s.mapDifficulty d
                        WHERE s.active = true
                          AND d.active = true
                          AND d.status = :status
                          AND u.active = true AND u.banned = false
                        """)
        List<SimulationScoreRow> findActiveRowsByDifficultyStatus(@Param("status") MapDifficultyStatus status);

        @Query("""
                        SELECT s.streak115 FROM Score s
                        LEFT JOIN com.accsaber.backend.model.entity.map.MapDifficultyComplexity c
                          ON c.mapDifficulty = s.mapDifficulty AND c.active = true
                        WHERE s.user.id = :userId
                          AND s.mapDifficulty.category.id = :categoryId
                          AND s.active = true
                          AND s.streak115 IS NOT NULL
                          AND (:minComplexity IS NULL OR c.complexity >= :minComplexity)
                          AND (:maxComplexityExclusive IS NULL OR c.complexity < :maxComplexityExclusive)
                        ORDER BY s.streak115 DESC
                        """)
        List<Integer> findTopStreak115ValuesByUserAndCategory(
                        @Param("userId") Long userId,
                        @Param("categoryId") UUID categoryId,
                        @Param("minComplexity") Double minComplexity,
                        @Param("maxComplexityExclusive") Double maxComplexityExclusive,
                        Pageable pageable);

        @Query("""
                        SELECT s.ap / (c.complexity - :shift) FROM Score s
                        JOIN com.accsaber.backend.model.entity.map.MapDifficultyComplexity c
                          ON c.mapDifficulty = s.mapDifficulty AND c.active = true
                        WHERE s.user.id = :userId
                          AND s.mapDifficulty.category.id = :categoryId
                          AND s.active = true
                          AND c.complexity > :shift
                          AND c.complexity >= :minComplexity
                          AND c.complexity < :maxComplexityExclusive
                        ORDER BY s.ap / (c.complexity - :shift) DESC
                        """)
        List<Double> findTopApPerComplexityByUserAndCategoryAndComplexityRange(
                        @Param("userId") Long userId,
                        @Param("categoryId") UUID categoryId,
                        @Param("minComplexity") Double minComplexity,
                        @Param("maxComplexityExclusive") Double maxComplexityExclusive,
                        @Param("shift") Double shift,
                        Pageable pageable);

        @Query("""
                        SELECT s, ucs.skillLevel FROM Score s
                        JOIN FETCH s.user u
                        JOIN com.accsaber.backend.model.entity.user.UserCategorySkill ucs
                          ON ucs.user.id = u.id AND ucs.category.id = :categoryId
                        WHERE s.mapDifficulty.id = :mapDifficultyId
                          AND s.active = true
                          AND u.active = true AND u.banned = false
                          AND s.user.id <> :excludeUserId
                          AND s.score > :minScore
                          AND s.ap IS NOT NULL
                          AND ucs.skillLevel IS NOT NULL
                        ORDER BY ABS(s.ap - :targetAp) ASC
                        """)
        List<Object[]> findSnipeCandidatesAboveBaselineWithSkill(
                        @Param("mapDifficultyId") UUID mapDifficultyId,
                        @Param("excludeUserId") Long excludeUserId,
                        @Param("minScore") Integer minScore,
                        @Param("categoryId") UUID categoryId,
                        @Param("targetAp") Double targetAp,
                        Pageable pageable);

        @Query("""
                        SELECT s.ap, ucs.skillLevel FROM Score s
                        JOIN s.user u
                        JOIN com.accsaber.backend.model.entity.user.UserCategorySkill ucs
                          ON ucs.user.id = u.id AND ucs.category.id = :categoryId
                        WHERE s.mapDifficulty.id = :mapDifficultyId
                          AND s.active = true
                          AND u.active = true AND u.banned = false
                          AND s.ap IS NOT NULL
                          AND ucs.skillLevel IS NOT NULL
                        ORDER BY s.ap DESC
                        """)
        List<Object[]> findLeaderboardApAndSkill(
                        @Param("mapDifficultyId") UUID mapDifficultyId,
                        @Param("categoryId") UUID categoryId);


        @Query("""
                        SELECT s.streak115 FROM Score s
                        JOIN s.user u
                        WHERE s.mapDifficulty.id = :mapDifficultyId
                          AND s.active = true
                          AND s.streak115 IS NOT NULL
                          AND u.active = true AND u.banned = false
                        ORDER BY s.streak115 DESC
                        """)
        List<Integer> findTopStreak115ValuesByMapDifficulty(
                        @Param("mapDifficultyId") UUID mapDifficultyId,
                        Pageable pageable);

        @Query("""
                        SELECT s FROM Score s
                        JOIN FETCH s.user
                        JOIN FETCH s.mapDifficulty d
                        JOIN FETCH d.map
                        WHERE s.user.id = :userId AND s.active = true
                        ORDER BY s.ap DESC
                        """)
        List<Score> findActiveByUserOrderByApDescWithMap(@Param("userId") Long userId);

        @Query("""
                        SELECT s.user.id FROM Score s
                        JOIN s.user u
                        WHERE s.active = true AND u.active = true AND u.banned = false
                        GROUP BY s.user.id
                        HAVING COUNT(s) >= :minScores
                        """)
        List<Long> findUserIdsWithAtLeastActiveScores(@Param("minScores") long minScores);

        @Query("""
                        SELECT s.user.id FROM Score s
                        JOIN s.user u
                        WHERE s.active = true AND u.active = true AND u.banned = false
                          AND u.playerInactive = false
                        GROUP BY s.user.id
                        HAVING COUNT(s) >= :minScores
                           AND MAX(COALESCE(s.timeSet, s.createdAt)) >= :playedSince
                        """)
        List<Long> findRecentlyActivePlayerIds(@Param("minScores") long minScores,
                        @Param("playedSince") Instant playedSince);

        @Query("""
                        SELECT s FROM Score s
                        JOIN FETCH s.user u
                        WHERE s.user.id IN :userIds
                        AND s.active = true
                        AND (:categoryId IS NULL OR s.mapDifficulty.category.id = :categoryId)
                        AND (CAST(:search AS string) IS NULL
                        OR search_normalize(s.mapDifficulty.map.songName) LIKE CONCAT('%', search_normalize(CAST(:search AS string)), '%')
                        OR search_normalize(s.mapDifficulty.map.songSubName) LIKE CONCAT('%', search_normalize(CAST(:search AS string)), '%'))
                        """)
        Page<Score> findActiveByUsers(
                        @Param("userIds") Collection<Long> userIds,
                        @Param("categoryId") UUID categoryId,
                        @Param("search") String search,
                        Pageable pageable);

        @Query(value = """
                        SELECT c.id, c.code, ranked.ap
                        FROM (SELECT md.category_id, s.ap,
                                     ROW_NUMBER() OVER (PARTITION BY md.category_id ORDER BY s.ap DESC) AS position
                              FROM scores s
                              JOIN map_difficulties md ON md.id = s.map_difficulty_id
                              WHERE s.user_id = :userId AND s.active = true) ranked
                        JOIN categories c ON c.id = ranked.category_id
                        WHERE ranked.position <= :limit AND c.active = true
                        ORDER BY c.code, ranked.position
                        """, nativeQuery = true)
        List<Object[]> findTopApByCategory(@Param("userId") Long userId, @Param("limit") int limit);

        @Query("""
                        SELECT s FROM Score s
                        WHERE s.user.id IN :userIds
                        AND s.mapDifficulty.id IN :mapDifficultyIds
                        AND s.active = true
                        """)
        List<Score> findActiveByUsersAndMapDifficultyIdIn(
                        @Param("userIds") Collection<Long> userIds,
                        @Param("mapDifficultyIds") Collection<UUID> mapDifficultyIds);

        @Query("""
                        SELECT s FROM Score s
                        JOIN FETCH s.mapDifficulty d
                        JOIN FETCH d.category c
                        LEFT JOIN FETCH c.scoreCurve
                        WHERE d.id = :mapDifficultyId
                          AND (s.supersedesReason IS NULL OR s.supersedesReason <> 'Campaign attempt')
                        ORDER BY s.user.id, COALESCE(s.timeSet, s.createdAt) ASC, s.createdAt ASC, s.id ASC
                        """)
        List<Score> findAllByDifficultyOrderedByUserAndTime(@Param("mapDifficultyId") UUID mapDifficultyId);

        @Query("""
                        SELECT s.user.id, s.mapDifficulty.id,
                               MAX(CASE WHEN s.supersedesReason IS NULL OR s.supersedesReason <> 'Campaign attempt'
                                        THEN s.streak115 END),
                               MAX(s.playCount),
                               GREATEST(MAX(COALESCE(s.timeSet, s.createdAt)),
                                        (SELECT MAX(p.endedAt) FROM Play p
                                         WHERE :everyPlay = true
                                           AND p.userId = s.user.id
                                           AND p.mapDifficultyId = s.mapDifficulty.id))
                        FROM Score s
                        WHERE s.user.id IN :userIds
                          AND s.mapDifficulty.id IN :mapDifficultyIds
                        GROUP BY s.user.id, s.mapDifficulty.id
                        """)
        List<Object[]> findAttemptAggregatesByUsersAndDifficulties(
                        @Param("userIds") Collection<Long> userIds,
                        @Param("mapDifficultyIds") Collection<UUID> mapDifficultyIds,
                        @Param("everyPlay") boolean everyPlay);

        @Query("""
                        SELECT s.id FROM Score s
                        JOIN Play p ON p.userId = s.user.id AND p.mapDifficultyId = s.mapDifficulty.id
                            AND p.endedAt BETWEEN s.timeSet - :window second AND s.timeSet + :window second
                        WHERE s.id IN :scoreIds AND p.replayId IS NOT NULL
                        """)
        Set<UUID> findIdsWithReplay(@Param("scoreIds") Collection<UUID> scoreIds, @Param("window") long window);

        @Query("SELECT COALESCE(SUM(s.xpGained), 0) FROM Score s WHERE s.user.id = :userId")
        double sumXpGainedByUserId(@Param("userId") Long userId);

        @Query("""
                        SELECT COUNT(s) FROM Score s
                        WHERE s.user.id = :userId
                          AND s.mapDifficulty.id = :mapDifficultyId
                          AND s.reweightDerivative = false
                        """)
        long countAttemptsByUserAndDifficulty(
                        @Param("userId") Long userId,
                        @Param("mapDifficultyId") UUID mapDifficultyId);

        @Query("SELECT COALESCE(SUM(s.xpGained), 0) FROM Score s WHERE s.user.id = :userId AND s.createdAt >= :since")
        double sumXpGainedByUserIdSince(@Param("userId") Long userId,
                        @Param("since") Instant since);

        @Query("SELECT DISTINCT s.mapDifficulty.id FROM Score s")
        List<UUID> findDistinctMapDifficultyIds();

        @Query("""
                        SELECT DISTINCT s.mapDifficulty.id FROM Score s
                        WHERE s.user.id = :userId AND s.active = true
                        """)
        List<UUID> findDistinctMapDifficultyIdsByUser(@Param("userId") Long userId);

        Optional<Score> findFirstByUser_IdAndActiveTrueOrderByTimeSetDesc(Long userId);

        @Modifying
        @Query(value = """
                        WITH ranked AS (
                                SELECT s.id, ROW_NUMBER() OVER (ORDER BY s.ap DESC, s.time_set ASC) AS new_rank
                                FROM scores s
                                JOIN users u ON s.user_id = u.id
                                WHERE s.map_difficulty_id = :difficultyId AND s.active = true
                                AND u.active = true AND u.banned = false
                        )
                        UPDATE scores s SET rank = r.new_rank, updated_at = NOW()
                        FROM ranked r WHERE s.id = r.id
                        """, nativeQuery = true)
        void reassignScoreRanks(@Param("difficultyId") UUID difficultyId);

        @Modifying
        @Query(value = """
                        UPDATE scores SET rank_when_set = rank, updated_at = NOW()
                        WHERE map_difficulty_id = :difficultyId AND active = true
                        """, nativeQuery = true)
        void syncRankWhenSetFromRank(@Param("difficultyId") UUID difficultyId);

        @Query(value = """
                        SELECT DISTINCT map_difficulty_id FROM scores WHERE active = true
                        """, nativeQuery = true)
        List<UUID> findDistinctActiveDifficultyIds();

        @Query(value = """
                        SELECT * FROM (
                            SELECT * FROM scores
                            WHERE user_id = :userId AND map_difficulty_id = :difficultyId
                            AND (supersedes_reason IS NULL OR supersedes_reason <> 'Campaign attempt')
                            AND time_set >= CAST(:since AS timestamptz)
                            UNION ALL
                            (SELECT * FROM scores
                            WHERE user_id = :userId AND map_difficulty_id = :difficultyId
                            AND (supersedes_reason IS NULL OR supersedes_reason <> 'Campaign attempt')
                            AND time_set < CAST(:since AS timestamptz)
                            ORDER BY time_set DESC
                            LIMIT 1)
                        ) combined
                        ORDER BY time_set ASC
                        """, nativeQuery = true)
        List<Score> findHistoric(
                        @Param("userId") Long userId,
                        @Param("difficultyId") UUID difficultyId,
                        @Param("since") Instant since);

        @Query("""
                        SELECT s FROM Score s
                        JOIN FETCH s.user u
                        WHERE s.mapDifficulty.id = :difficultyId
                        AND s.rankWhenSet = 1
                        AND u.active = true AND u.banned = false
                        ORDER BY s.createdAt ASC
                        """)
        List<Score> findAllTopOnes(@Param("difficultyId") UUID difficultyId);

        @Query("""
                        SELECT s FROM Score s
                        JOIN FETCH s.user u
                        WHERE s.mapDifficulty.id IN :difficultyIds
                        AND s.rank = 1
                        AND s.active = true
                        AND u.active = true AND u.banned = false
                        """)
        List<Score> findCurrentTopOnes(@Param("difficultyIds") List<UUID> difficultyIds);

        @Query(value = """
                        SELECT COUNT(*) FROM scores s
                        JOIN users u ON s.user_id = u.id
                        WHERE s.map_difficulty_id = :difficultyId AND s.active = true
                        AND u.active = true AND u.banned = false
                        AND (s.ap > :ap OR (s.ap = :ap AND s.time_set < :timeSet))
                        """, nativeQuery = true)
        int countActiveScoresRankedAbove(@Param("difficultyId") UUID difficultyId,
                        @Param("ap") Double ap,
                        @Param("timeSet") Instant timeSet);

        @Modifying
        @Query(value = """
                        UPDATE scores SET rank = rank + 1, updated_at = NOW()
                        WHERE map_difficulty_id = :difficultyId AND active = true AND rank >= :fromRank
                        """, nativeQuery = true)
        void shiftScoreRanksDown(@Param("difficultyId") UUID difficultyId, @Param("fromRank") int fromRank);

        @Modifying
        @Query(value = """
                        UPDATE scores SET rank = rank - 1, updated_at = NOW()
                        WHERE map_difficulty_id = :difficultyId AND active = true AND rank > :removedRank
                        """, nativeQuery = true)
        void shiftScoreRanksUp(@Param("difficultyId") UUID difficultyId, @Param("removedRank") int removedRank);

        @Query("SELECT s.id FROM Score s WHERE s.user.id = :userId AND s.mapDifficulty.id = :difficultyId")
        List<UUID> findIdsByUserAndDifficulty(@Param("userId") Long userId,
                        @Param("difficultyId") UUID difficultyId);

        @Modifying
        @Query(value = "UPDATE scores SET supersedes_id = NULL WHERE supersedes_id IN (:scoreIds)", nativeQuery = true)
        void nullifySupersedesReferences(@Param("scoreIds") List<UUID> scoreIds);

        @Modifying
        @Query(value = "UPDATE user_category_statistics SET top_play_id = NULL WHERE top_play_id IN (:scoreIds)", nativeQuery = true)
        void nullifyTopPlayReferences(@Param("scoreIds") List<UUID> scoreIds);

        @Modifying
        @Query(value = "UPDATE user_milestone_links SET achieved_with_score_id = NULL WHERE achieved_with_score_id IN (:scoreIds)", nativeQuery = true)
        void nullifyMilestoneScoreReferences(@Param("scoreIds") List<UUID> scoreIds);


        @Modifying
        @Query(value = "DELETE FROM merge_score_actions WHERE score_id IN (:scoreIds)", nativeQuery = true)
        void deleteMergeScoreActions(@Param("scoreIds") List<UUID> scoreIds);

        @Modifying
        @Query(value = "DELETE FROM scores WHERE id IN (:scoreIds)", nativeQuery = true)
        void hardDeleteByIds(@Param("scoreIds") List<UUID> scoreIds);

        String TOP_STREAK_FROM = """
                        FROM Score s
                        JOIN s.user u
                        JOIN s.mapDifficulty d
                        WHERE s.streak115 IS NOT NULL
                        AND (s.supersedesReason IS NULL OR s.supersedesReason <> 'Campaign attempt')
                        AND u.active = true AND u.banned = false
                        AND (:categoryId IS NULL OR d.category.id = :categoryId)
                        AND (CAST(:country AS string) IS NULL OR LOWER(u.country) = LOWER(CAST(:country AS string)))
                        AND (:userIds IS NULL OR s.user.id IN :userIds)
                        AND NOT EXISTS (
                            SELECT 1 FROM Score s2
                            WHERE s2.user.id = s.user.id
                            AND s2.mapDifficulty.id = s.mapDifficulty.id
                            AND s2.streak115 IS NOT NULL
                            AND (s2.supersedesReason IS NULL OR s2.supersedesReason <> 'Campaign attempt')
                            AND (s2.streak115 > s.streak115
                                OR (s2.streak115 = s.streak115 AND s2.ap > s.ap)
                                OR (s2.streak115 = s.streak115 AND s2.ap = s.ap AND s2.score > s.score)
                                OR (s2.streak115 = s.streak115 AND s2.ap = s.ap AND s2.score = s.score AND s2.id > s.id))
                        )
                        """;

        @Query(value = "SELECT s.id " + TOP_STREAK_FROM + " ORDER BY s.streak115 DESC, s.ap DESC, s.score DESC",
                        countQuery = "SELECT COUNT(s) " + TOP_STREAK_FROM)
        Page<UUID> findTopStreakIds(@Param("categoryId") UUID categoryId, @Param("country") String country,
                        @Param("userIds") Collection<Long> userIds,
                        Pageable pageable);

        String TOP_AP_FROM = """
                        FROM Score s
                        JOIN s.user u
                        JOIN s.mapDifficulty d
                        WHERE s.active = true
                        AND u.active = true AND u.banned = false
                        AND (:categoryId IS NULL OR d.category.id = :categoryId)
                        AND (CAST(:country AS string) IS NULL OR LOWER(u.country) = LOWER(CAST(:country AS string)))
                        AND (:userIds IS NULL OR s.user.id IN :userIds)
                        """;

        @Query(value = "SELECT s.id " + TOP_AP_FROM + " ORDER BY s.ap DESC, s.score DESC",
                        countQuery = "SELECT COUNT(s) " + TOP_AP_FROM)
        Page<UUID> findTopApIds(@Param("categoryId") UUID categoryId, @Param("country") String country,
                        @Param("userIds") Collection<Long> userIds,
                        Pageable pageable);

        @Query("""
                        SELECT s FROM Score s
                        JOIN FETCH s.user u
                        JOIN FETCH s.mapDifficulty d
                        JOIN FETCH d.map m
                        JOIN FETCH d.category c
                        WHERE s.id IN :ids
                        """)
        List<Score> findDetailedByIds(@Param("ids") List<UUID> ids);

        @Query(value = """
                        SELECT s_b, s_a
                        FROM Score s_b
                        JOIN FETCH s_b.mapDifficulty d
                        JOIN FETCH d.map
                        JOIN FETCH d.category c
                        LEFT JOIN Score s_a
                          ON s_a.mapDifficulty = s_b.mapDifficulty
                         AND s_a.user.id = :sniperId
                         AND s_a.active = true
                        WHERE s_b.user.id = :targetId
                          AND s_b.active = true
                          AND d.active = true
                          AND (s_a.id IS NULL OR s_b.score > s_a.score)
                          AND (:allowPlayed = true OR s_a.id IS NULL)
                          AND (:allowUnplayed = true OR s_a.id IS NOT NULL)
                          AND (:categoryId IS NULL OR c.id = :categoryId)
                          AND (:overallOnly = false OR c.countForOverall = true)
                        """, countQuery = """
                        SELECT COUNT(s_b)
                        FROM Score s_b
                        JOIN s_b.mapDifficulty d
                        JOIN d.category c
                        LEFT JOIN Score s_a
                          ON s_a.mapDifficulty = s_b.mapDifficulty
                         AND s_a.user.id = :sniperId
                         AND s_a.active = true
                        WHERE s_b.user.id = :targetId
                          AND s_b.active = true
                          AND d.active = true
                          AND (s_a.id IS NULL OR s_b.score > s_a.score)
                          AND (:allowPlayed = true OR s_a.id IS NULL)
                          AND (:allowUnplayed = true OR s_a.id IS NOT NULL)
                          AND (:categoryId IS NULL OR c.id = :categoryId)
                          AND (:overallOnly = false OR c.countForOverall = true)
                        """)
        Page<Object[]> findSnipePairs(
                        @Param("sniperId") Long sniperId,
                        @Param("targetId") Long targetId,
                        @Param("categoryId") UUID categoryId,
                        @Param("overallOnly") boolean overallOnly,
                        @Param("allowPlayed") boolean allowPlayed,
                        @Param("allowUnplayed") boolean allowUnplayed,
                        Pageable pageable);

        @Query("""
                        SELECT COUNT(s) > 0 FROM Score s
                        JOIN s.user u
                        WHERE s.mapDifficulty.id = :mapDifficultyId
                          AND s.user.id IN :rivalIds
                          AND s.active = true
                          AND u.active = true AND u.banned = false
                          AND s.score < :score
                        """)
        boolean existsRivalScoreBelow(
                        @Param("mapDifficultyId") UUID mapDifficultyId,
                        @Param("rivalIds") Collection<Long> rivalIds,
                        @Param("score") Integer score);

        @Query("""
                        SELECT COUNT(s) > 0 FROM Score s
                        WHERE s.user.id = :userId
                          AND s.mapDifficulty.id = :mapDifficultyId
                          AND s.id <> :scoreId
                          AND COALESCE(s.timeSet, s.createdAt) < :playedAt
                          AND (s.supersedesReason IS NULL OR s.supersedesReason <> 'Campaign attempt')
                          AND ((COALESCE(s.timeSet, s.createdAt) >= :pbSince
                                AND (s.supersedesReason IS NULL
                                     OR s.supersedesReason NOT IN ('Worse score', 'Partial attempt')))
                               OR (COALESCE(s.timeSet, s.createdAt) >= :playSince AND s.ap >= :minAp))
                        """)
        boolean hasPbOrQualifyingPlaySince(
                        @Param("userId") Long userId,
                        @Param("mapDifficultyId") UUID mapDifficultyId,
                        @Param("scoreId") UUID scoreId,
                        @Param("playedAt") Instant playedAt,
                        @Param("pbSince") Instant pbSince,
                        @Param("playSince") Instant playSince,
                        @Param("minAp") double minAp);

        @Query("""
                        SELECT COUNT(s) > 0 FROM Score s
                        WHERE s.user.id = :userId
                          AND s.mapDifficulty.id = :mapDifficultyId
                          AND COALESCE(s.timeSet, s.createdAt) < :before
                          AND (s.supersedesReason IS NULL
                               OR s.supersedesReason NOT IN ('Worse score', 'Partial attempt', 'Campaign attempt'))
                        """)
        boolean hasPbBefore(
                        @Param("userId") Long userId,
                        @Param("mapDifficultyId") UUID mapDifficultyId,
                        @Param("before") Instant before);

        @Query("""
                        SELECT COUNT(t) > 0 FROM Score mine
                        JOIN Score t ON t.mapDifficulty = mine.mapDifficulty AND t.active = true
                        LEFT JOIN mine.supersedes previous
                        WHERE mine.id = :scoreId
                          AND t.user.id IN :playerIds
                          AND t.score < mine.score
                          AND (previous.id IS NULL OR previous.score <= t.score)
                        """)
        boolean passesAnyPlayer(@Param("scoreId") UUID scoreId, @Param("playerIds") Collection<Long> playerIds);

        @Query("""
                        SELECT COUNT(earlier) > 0 FROM Score mine
                        JOIN Score earlier ON earlier.mapDifficulty = mine.mapDifficulty
                        JOIN ClanMember member ON member.user = earlier.user
                        WHERE mine.id = :scoreId
                          AND member.clan.id = :clanId
                          AND member.leftAt IS NULL
                          AND earlier.createdAt < mine.createdAt
                          AND COALESCE(earlier.timeSet, earlier.createdAt) >= :since
                          AND (earlier.supersedesReason IS NULL
                               OR earlier.supersedesReason NOT IN ('Partial attempt', 'Campaign attempt'))
                        """)
        boolean hasEarlierClanScoreOnMap(@Param("scoreId") UUID scoreId, @Param("clanId") UUID clanId,
                        @Param("since") Instant since);

        @Query(value = """
                        SELECT s.map_difficulty_id
                        FROM user_category_statistics ucs
                        JOIN categories overall ON overall.id = ucs.category_id AND overall.code = 'overall'
                        JOIN scores s ON s.user_id = ucs.user_id
                            AND COALESCE(s.time_set, s.created_at) >= :since
                            AND s.supersedes_reason IS DISTINCT FROM 'Campaign attempt'
                        JOIN map_difficulties d ON d.id = s.map_difficulty_id
                            AND d.category_id = :categoryId
                            AND d.status = 'ranked'
                            AND d.active = true
                        WHERE ucs.active = true
                          AND ucs.ranking <= :topPlayers
                        GROUP BY s.map_difficulty_id
                        ORDER BY COUNT(DISTINCT s.user_id) DESC, MAX(COALESCE(s.time_set, s.created_at)) DESC
                        LIMIT 1
                        """, nativeQuery = true)
        UUID findMostPlayedMapId(@Param("categoryId") UUID categoryId, @Param("topPlayers") int topPlayers,
                        @Param("since") Instant since);

        @Query(value = """
                        SELECT d.id
                        FROM map_difficulties d
                        LEFT JOIN (SELECT s.map_difficulty_id, MAX(COALESCE(s.time_set, s.created_at)) AS at
                                   FROM user_category_statistics ucs
                                   JOIN categories overall ON overall.id = ucs.category_id AND overall.code = 'overall'
                                   JOIN scores s ON s.user_id = ucs.user_id
                                       AND COALESCE(s.time_set, s.created_at) >= :since
                                       AND s.supersedes_reason IS DISTINCT FROM 'Campaign attempt'
                                   WHERE ucs.active = true
                                     AND ucs.ranking <= :topPlayers
                                   GROUP BY s.map_difficulty_id) played ON played.map_difficulty_id = d.id
                        WHERE d.category_id = :categoryId
                          AND d.status = 'ranked'
                          AND d.active = true
                        ORDER BY GREATEST(d.ranked_at, played.at)
                        LIMIT 1
                        """, nativeQuery = true)
        UUID findLeastPlayedMapId(@Param("categoryId") UUID categoryId, @Param("topPlayers") int topPlayers,
                        @Param("since") Instant since);

        @Query("""
                        SELECT u FROM User u
                        WHERE u.id IN :candidateIds
                          AND (SELECT COUNT(t) FROM Score t
                               JOIN t.mapDifficulty d
                               JOIN Score mine ON mine.mapDifficulty = d AND mine.active = true
                                              AND mine.user.id = :userId
                               WHERE t.user.id = u.id
                                 AND t.active = true
                                 AND d.active = true
                                 AND d.category.id = :categoryId
                                 AND t.score > mine.score) >= :maps
                        ORDER BY u.id
                        """)
        List<User> findPlayersAheadOnMaps(
                        @Param("userId") Long userId,
                        @Param("categoryId") UUID categoryId,
                        @Param("candidateIds") Collection<Long> candidateIds,
                        @Param("maps") long maps);

        @Query("""
                        SELECT t, mine.ap FROM Score t
                        JOIN FETCH t.user u
                        JOIN FETCH t.mapDifficulty d
                        JOIN FETCH d.map
                        JOIN Score mine ON mine.mapDifficulty = d AND mine.active = true AND mine.user.id = :userId
                        JOIN com.accsaber.backend.model.entity.user.UserCategorySkill k
                          ON k.user = u AND k.category = d.category
                        LEFT JOIN t.supersedes previous
                        WHERE d.category.id = :categoryId
                          AND d.active = true
                          AND t.active = true
                          AND t.timeSet >= :since
                          AND u.id <> :userId
                          AND u.active = true AND u.banned = false
                          AND t.score > mine.score
                          AND (mine.timeSet IS NULL OR mine.timeSet < t.timeSet)
                          AND (previous.id IS NULL OR previous.score <= mine.score)
                          AND k.skillLevel BETWEEN :skillLevel - :reach AND :skillLevel + :reach
                        ORDER BY t.timeSet DESC, t.id
                        """)
        List<Object[]> findRecentPassesOnUser(
                        @Param("userId") Long userId,
                        @Param("categoryId") UUID categoryId,
                        @Param("since") Instant since,
                        @Param("skillLevel") double skillLevel,
                        @Param("reach") double reach,
                        Pageable pageable);

        interface ScoreCycle {
                long getPlays();

                long getPbs();

                double getXp();

                long getPlayers();
        }

        @Query(value = """
                        SELECT COUNT(DISTINCT (p.user_id, p.map_difficulty_id, p.played_at)) AS plays,
                               COUNT(DISTINCT (p.user_id, p.map_difficulty_id, p.played_at))
                                   FILTER (WHERE p.pb) AS pbs,
                               COALESCE(SUM(p.xp_gained), 0) AS xp,
                               COUNT(DISTINCT p.user_id) FILTER (WHERE p.pb) AS players
                        FROM (SELECT s.user_id,
                                     s.map_difficulty_id,
                                     COALESCE(s.time_set, s.created_at) AS played_at,
                                     s.xp_gained,
                                     s.supersedes_reason IS NULL
                                         OR s.supersedes_reason NOT IN ('Worse score', 'Partial attempt') AS pb
                              FROM scores s
                              JOIN map_difficulties d ON d.id = s.map_difficulty_id
                              WHERE s.user_id IN (:userIds)
                                AND COALESCE(s.time_set, s.created_at) > :since
                                AND COALESCE(s.time_set, s.created_at) <= :until
                                AND (CAST(:categoryId AS uuid) IS NULL OR d.category_id = CAST(:categoryId AS uuid))
                                AND s.supersedes_reason IS DISTINCT FROM 'Campaign attempt') p
                        GROUP BY FLOOR(EXTRACT(EPOCH FROM CAST(:until AS timestamptz) - p.played_at) / :cycleSeconds)
                        """, nativeQuery = true)
        List<ScoreCycle> findCycles(
                        @Param("userIds") Collection<Long> userIds,
                        @Param("categoryId") UUID categoryId,
                        @Param("since") Instant since,
                        @Param("until") Instant until,
                        @Param("cycleSeconds") long cycleSeconds);

        @Query(value = """
                        SELECT COUNT(*)
                        FROM (SELECT p.played_at,
                                     LAG(p.played_at) OVER (PARTITION BY p.map_difficulty_id, p.player
                                                            ORDER BY p.played_at) AS previous
                              FROM (SELECT s.map_difficulty_id,
                                           COALESCE(s.time_set, s.created_at) AS played_at,
                                           CASE WHEN :ownPbs THEN s.user_id END AS player
                                    FROM scores s
                                    WHERE s.user_id IN (:userIds)
                                      AND COALESCE(s.time_set, s.created_at)
                                          > CAST(:since AS timestamptz) - make_interval(days => :days)
                                      AND COALESCE(s.time_set, s.created_at) <= :until
                                      AND (s.supersedes_reason IS NULL
                                           OR s.supersedes_reason NOT IN ('Partial attempt', 'Campaign attempt'))
                                      AND (NOT :ownPbs OR s.supersedes_reason IS DISTINCT FROM 'Worse score')) p) f
                        WHERE f.played_at > :since
                          AND (f.previous IS NULL OR f.previous < f.played_at - make_interval(days => :days))
                        GROUP BY FLOOR(EXTRACT(EPOCH FROM CAST(:until AS timestamptz) - f.played_at) / 604800)
                        """, nativeQuery = true)
        List<Long> findWeeklyUntouchedMaps(
                        @Param("userIds") Collection<Long> userIds,
                        @Param("ownPbs") boolean ownPbs,
                        @Param("days") int days,
                        @Param("since") Instant since,
                        @Param("until") Instant until);

        @Query(value = """
                        SELECT COALESCE(MAX(r.streak_115) FILTER (WHERE r.nth = :scores), 0) AS streak
                        FROM (SELECT p.week, p.streak_115,
                                     ROW_NUMBER() OVER (PARTITION BY p.week ORDER BY p.streak_115 DESC) AS nth
                              FROM (SELECT s.streak_115,
                                           FLOOR(EXTRACT(EPOCH FROM COALESCE(s.time_set, s.created_at)
                                                                    - CAST(:since AS timestamptz)) / 604800) AS week
                                    FROM scores s
                                    JOIN map_difficulties d ON d.id = s.map_difficulty_id
                                    WHERE s.user_id = :userId
                                      AND d.category_id = :categoryId
                                      AND s.streak_115 IS NOT NULL
                                      AND COALESCE(s.time_set, s.created_at) >= :since
                                      AND s.supersedes_reason IS DISTINCT FROM 'Campaign attempt') p) r
                        GROUP BY r.week
                        ORDER BY streak DESC
                        """, nativeQuery = true)
        List<Integer> findWeeklyStreaks(@Param("userId") Long userId, @Param("categoryId") UUID categoryId,
                        @Param("since") Instant since, @Param("scores") int scores);

        interface PassCount {
                Long getUserId();

                int getMaps();
        }

        @Query(value = """
                        WITH mine AS (
                            SELECT s.map_difficulty_id, s.score, s.time_set,
                                   FLOOR(EXTRACT(EPOCH FROM s.time_set - CAST(:since AS timestamptz))
                                         / :cycleSeconds) AS cycle
                            FROM scores s
                            JOIN map_difficulties d ON d.id = s.map_difficulty_id
                            WHERE s.user_id = :userId
                              AND s.active = true
                              AND d.active = true
                              AND d.category_id = :categoryId
                              AND s.time_set >= :since
                        ), passed AS (
                            SELECT t.user_id, COUNT(*) AS maps,
                                   ROW_NUMBER() OVER (PARTITION BY t.user_id ORDER BY COUNT(*) DESC) AS nth
                            FROM mine m
                            JOIN scores t ON t.map_difficulty_id = m.map_difficulty_id
                                AND t.active = true
                                AND t.user_id IN (:playerIds)
                                AND t.score < m.score
                                AND t.time_set < m.time_set
                            GROUP BY t.user_id, m.cycle
                        )
                        SELECT p.user_id AS "userId", p.maps
                        FROM passed p
                        JOIN (SELECT COUNT(DISTINCT cycle) AS active FROM mine) c
                            ON c.active >= :minCycles AND p.nth = CEIL(c.active * CAST(:share AS numeric))
                        """, nativeQuery = true)
        List<PassCount> findUsualPasses(
                        @Param("userId") Long userId,
                        @Param("categoryId") UUID categoryId,
                        @Param("playerIds") Collection<Long> playerIds,
                        @Param("since") Instant since,
                        @Param("cycleSeconds") long cycleSeconds,
                        @Param("minCycles") int minCycles,
                        @Param("share") double share);

        @Query("""
                        SELECT 1.0 * (s.score - previous.score) / d.maxScore FROM Score s
                        JOIN s.supersedes previous
                        JOIN s.mapDifficulty d
                        WHERE s.user.id = :userId
                          AND d.category.id = :categoryId
                          AND s.score > previous.score
                        ORDER BY COALESCE(s.timeSet, s.createdAt) DESC
                        """)
        List<Double> findRecentPbAccGains(@Param("userId") Long userId, @Param("categoryId") UUID categoryId,
                        Pageable pageable);

        interface PlayedRank {
                int getWeek();

                Integer getRank();

                Integer getPreviousRank();

                default boolean isNewTop(int top) {
                        return getRank() != null && getRank() <= top
                                        && (getPreviousRank() == null || getPreviousRank() > top);
                }
        }

        @Query(value = """
                        SELECT CAST(FLOOR(EXTRACT(EPOCH FROM COALESCE(s.time_set, s.created_at)
                                                             - CAST(:since AS timestamptz)) / 604800) AS integer) AS week,
                               CASE WHEN COALESCE(s.supersedes_reason, '') NOT IN ('Worse score', 'Partial attempt')
                                     AND (previous.id IS NULL OR s.score > previous.score)
                                    THEN GREATEST(s.rank_when_set, pb.rank) END AS rank,
                               previous.rank AS "previousRank"
                        FROM scores s
                        JOIN map_difficulties d ON d.id = s.map_difficulty_id
                        LEFT JOIN scores previous ON previous.id = s.supersedes_id
                        LEFT JOIN scores pb ON pb.user_id = s.user_id AND pb.map_difficulty_id = s.map_difficulty_id
                            AND pb.active = true
                        WHERE s.user_id = :userId
                          AND d.category_id = :categoryId
                          AND COALESCE(s.time_set, s.created_at) >= :since
                          AND s.supersedes_reason IS DISTINCT FROM 'Campaign attempt'
                        """, nativeQuery = true)
        List<PlayedRank> findPlayedRanks(@Param("userId") Long userId, @Param("categoryId") UUID categoryId,
                        @Param("since") Instant since);

        interface LastPlayedView {
                Long getUserId();

                Instant getLastPlayedAt();
        }

        @Query(value = """
                        SELECT u.id AS userId,
                               (SELECT MAX(COALESCE(s.time_set, s.created_at)) FROM scores s
                                WHERE s.user_id = u.id) AS lastPlayedAt
                        FROM users u
                        WHERE u.id IN (:userIds)
                        """, nativeQuery = true)
        List<LastPlayedView> findLastScoreTimes(@Param("userIds") Collection<Long> userIds);
}
