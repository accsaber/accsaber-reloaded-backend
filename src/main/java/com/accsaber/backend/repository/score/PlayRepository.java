package com.accsaber.backend.repository.score;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.model.entity.score.PlayEndType;

public interface PlayRepository extends JpaRepository<Play, Play.Key> {

    String IS_SAME_PLAY = """
            s.user.id = p.userId
            AND s.mapDifficulty.id = p.mapDifficultyId
            AND COALESCE(s.timeSet, s.createdAt)
                BETWEEN p.endedAt - :window second AND p.endedAt + :window second
            """;

    String IS_SCORED = "EXISTS (SELECT 1 FROM Score s WHERE " + IS_SAME_PLAY + ")";

    String IS_PB = "EXISTS (SELECT 1 FROM Score s WHERE s.active = true AND " + IS_SAME_PLAY + ")";

    String COMPLETED_RANKED = """
             FROM Play p
            JOIN MapDifficulty d ON d.id = p.mapDifficultyId
            WHERE p.userId = :userId
              AND (:categoryId IS NULL OR d.category.id = :categoryId)
              AND d.status = com.accsaber.backend.model.entity.map.MapDifficultyStatus.RANKED
              AND d.active = true
              AND p.endType = com.accsaber.backend.model.entity.score.PlayEndType.completed
            """;

    String VIEW = "SELECT p AS play, d AS mapDifficulty, CASE WHEN " + IS_SCORED + """
             THEN true ELSE false END AS scored
            FROM Play p
            JOIN MapDifficulty d ON d.id = p.mapDifficultyId
            JOIN FETCH d.map
            LEFT JOIN FETCH d.category
            WHERE p.userId = :userId
            """;

    String VISIBLE = " AND (:mapDifficultyId IS NULL OR p.mapDifficultyId = :mapDifficultyId)"
            + " AND (:endTypes IS NULL OR p.endType IN :endTypes)"
            + " AND (:everyPlay = true OR " + IS_SCORED + ")";

    interface PlayView {

        Play getPlay();

        MapDifficulty getMapDifficulty();

        boolean getScored();
    }

    interface PlayCount {

        Integer getPosition();

        PlayEndType getEndType();

        long getPlays();

        long getLastDay();

        long getLastWeek();
    }

    interface PlayCycle {

        long getCompleted();

        long getInARow();

        double getSeconds();
    }

    @Query(value = VIEW + VISIBLE + " ORDER BY p.endedAt DESC",
            countQuery = "SELECT COUNT(p) FROM Play p WHERE p.userId = :userId" + VISIBLE)
    Page<PlayView> findByUser(@Param("userId") Long userId, @Param("mapDifficultyId") UUID mapDifficultyId,
            @Param("endTypes") Collection<PlayEndType> endTypes, @Param("everyPlay") boolean everyPlay,
            @Param("window") long window, Pageable pageable);

    @Query(VIEW + " AND p.endedAt BETWEEN :from AND :to")
    List<PlayView> findEndedBetween(@Param("userId") Long userId, @Param("from") Instant from,
            @Param("to") Instant to, @Param("window") long window);

    @Query("""
            SELECT p.cuts FROM Play p
            WHERE p.userId = :userId AND p.mapDifficultyId = :mapDifficultyId AND p.endedAt < :before
              AND p.endType = com.accsaber.backend.model.entity.score.PlayEndType.completed
              AND (:everyPlay = true OR """ + " " + IS_SCORED + ") ORDER BY p.endedAt DESC LIMIT 1")
    Optional<byte[]> findCutsBefore(@Param("userId") Long userId, @Param("mapDifficultyId") UUID mapDifficultyId,
            @Param("before") Instant before, @Param("everyPlay") boolean everyPlay, @Param("window") long window);

    @Query("""
            SELECT p FROM Play p
            WHERE p.userId = :userId AND p.mapDifficultyId <> :mapDifficultyId AND p.endedAt < :before
              AND p.endType = com.accsaber.backend.model.entity.score.PlayEndType.completed
              AND p.swings IS NOT NULL
              AND (:everyPlay = true OR """ + " " + IS_SCORED + ") ORDER BY p.endedAt DESC")
    List<Play> findOnOtherMapsBefore(@Param("userId") Long userId, @Param("mapDifficultyId") UUID mapDifficultyId,
            @Param("before") Instant before, @Param("everyPlay") boolean everyPlay, @Param("window") long window,
            Pageable pageable);

    @Query("SELECT COUNT(DISTINCT p.userId) FROM Play p WHERE p.userId IN :userIds AND p.endedAt > :since")
    int countPlayersSince(@Param("userIds") Collection<Long> userIds, @Param("since") Instant since);

    @Query("SELECT p.cuts" + COMPLETED_RANKED + " AND p.endedAt >= :since ORDER BY p.endedAt DESC")
    List<byte[]> findRecentCuts(@Param("userId") Long userId, @Param("categoryId") UUID categoryId,
            @Param("since") Instant since, Pageable pageable);

    @Query(value = """
            WITH recent AS (
                SELECT p.user_id, p.ended_at, p.end_type,
                       COALESCE(LEAST(p.finished_time, d.duration), 0) AS seconds,
                       FLOOR(EXTRACT(EPOCH FROM CAST(:until AS timestamptz) - p.ended_at) / :cycleSeconds) AS cycle
                FROM plays p
                JOIN map_difficulties d ON d.id = p.map_difficulty_id AND d.status = 'ranked' AND d.active = true
                WHERE p.user_id IN (:userIds)
                  AND p.ended_at > :since
                  AND p.ended_at <= :until
                  AND (CAST(:categoryId AS uuid) IS NULL OR d.category_id = CAST(:categoryId AS uuid))
            ), runs AS (
                SELECT cycle, user_id, end_type, seconds,
                       COUNT(*) FILTER (WHERE end_type <> 'completed')
                           OVER (PARTITION BY cycle, user_id ORDER BY ended_at) AS run
                FROM recent
            ), counted AS (
                SELECT cycle, COUNT(*) FILTER (WHERE end_type = 'completed') AS completed, SUM(seconds) AS seconds
                FROM runs
                GROUP BY cycle, user_id, run
            )
            SELECT CAST(SUM(completed) AS bigint) AS completed,
                   MAX(completed) AS "inARow",
                   SUM(seconds) AS seconds
            FROM counted
            GROUP BY cycle
            """, nativeQuery = true)
    List<PlayCycle> findCycles(@Param("userIds") Collection<Long> userIds, @Param("categoryId") UUID categoryId,
            @Param("since") Instant since, @Param("until") Instant until, @Param("cycleSeconds") long cycleSeconds);

    @Query("SELECT p.endedAt" + COMPLETED_RANKED + " AND NOT array_intersects(p.modifierIds, :speedUpIds) AND " + IS_PB
            + " ORDER BY p.endedAt DESC")
    List<Instant> findNormalSpeedPbTimes(@Param("userId") Long userId, @Param("categoryId") UUID categoryId,
            @Param("speedUpIds") UUID[] speedUpIds, @Param("window") long window, Pageable pageable);

    @Query(value = """
            SELECT DISTINCT ON (p.user_id) p.cuts
            FROM plays p
            WHERE p.map_difficulty_id = :mapDifficultyId AND p.end_type = 'completed'
            ORDER BY p.user_id, p.ended_at DESC
            LIMIT :players
            """, nativeQuery = true)
    List<byte[]> findLatestCutsPerPlayer(@Param("mapDifficultyId") UUID mapDifficultyId,
            @Param("players") int players);

    @Query("""
            SELECT p.cuts FROM Play p
            JOIN UserCategorySkill k ON k.user.id = p.userId AND k.category.id = :categoryId
            JOIN k.user u
            WHERE p.mapDifficultyId = :mapDifficultyId
              AND p.userId <> :userId
              AND p.endType = com.accsaber.backend.model.entity.score.PlayEndType.completed
              AND k.skillLevel BETWEEN :skillLevel - :reach AND :skillLevel + :reach
              AND u.active = true AND u.banned = false
              AND """ + " " + IS_PB + " ORDER BY ABS(k.skillLevel - :skillLevel), p.userId")
    List<byte[]> findPbCutsOfNearestPlayers(@Param("mapDifficultyId") UUID mapDifficultyId,
            @Param("categoryId") UUID categoryId, @Param("userId") Long userId,
            @Param("skillLevel") double skillLevel, @Param("reach") double reach, @Param("window") long window,
            Pageable pageable);

    @Query(value = """
            SELECT CASE WHEN p.end_type IS DISTINCT FROM 'completed' AND p.finished_time IS NOT NULL
                             AND d.duration > 0
                        THEN CAST(LEAST(99, GREATEST(0, FLOOR(p.finished_time * 100 / d.duration))) AS integer)
                   END AS position,
                   p.end_type AS "endType",
                   COUNT(*) AS plays,
                   COUNT(*) FILTER (WHERE p.ended_at >= NOW() - INTERVAL '1 day') AS "lastDay",
                   COUNT(*) FILTER (WHERE p.ended_at >= NOW() - INTERVAL '7 days') AS "lastWeek"
            FROM plays p
            JOIN map_difficulties d ON d.id = p.map_difficulty_id
            WHERE p.map_difficulty_id = :mapDifficultyId
            GROUP BY 1, 2
            ORDER BY 1, 2
            """, nativeQuery = true)
    List<PlayCount> countByMap(@Param("mapDifficultyId") UUID mapDifficultyId);

    @Modifying
    @Transactional
    @Query(value = """
            INSERT INTO plays (user_id, ended_at, map_difficulty_id, end_type, pauses, finished_time, modifier_ids,
                               cuts, swings, bomb_hits, wall_hits, pause_info)
            VALUES (:#{#play.userId}, :#{#play.endedAt}, :#{#play.mapDifficultyId}, :#{#play.endType?.name()},
                    :#{#play.pauses}, :#{#play.finishedTime}, :#{#play.modifierIds}, :#{#play.cuts}, :#{#play.swings},
                    :#{#play.bombHits}, :#{#play.wallHits}, :#{#play.pauseInfo})
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int record(@Param("play") Play play);

    @Modifying
    @Transactional
    @Query("""
            UPDATE Play p SET p.replayId = :replayId, p.replayBytes = :bytes
            WHERE p.userId = :userId AND p.endedAt = :endedAt AND p.replayId IS NULL
            """)
    int attachReplay(@Param("userId") Long userId, @Param("endedAt") Instant endedAt,
            @Param("replayId") UUID replayId, @Param("bytes") int bytes);
}
