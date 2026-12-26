package com.accsaber.backend.repository.score;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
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

    String IS_SCORED = """
            EXISTS (SELECT 1 FROM Score s
                    WHERE s.user.id = p.userId
                      AND s.mapDifficulty.id = p.mapDifficultyId
                      AND COALESCE(s.timeSet, s.createdAt)
                          BETWEEN p.endedAt - :window second AND p.endedAt + :window second)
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

    @Query(value = VIEW + VISIBLE + " ORDER BY p.endedAt DESC",
            countQuery = "SELECT COUNT(p) FROM Play p WHERE p.userId = :userId" + VISIBLE)
    Page<PlayView> findByUser(@Param("userId") Long userId, @Param("mapDifficultyId") UUID mapDifficultyId,
            @Param("endTypes") Collection<PlayEndType> endTypes, @Param("everyPlay") boolean everyPlay,
            @Param("window") long window, Pageable pageable);

    @Query(VIEW + " AND p.endedAt BETWEEN :from AND :to")
    List<PlayView> findEndedBetween(@Param("userId") Long userId, @Param("from") Instant from,
            @Param("to") Instant to, @Param("window") long window);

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
    void record(@Param("play") Play play);

    @Modifying
    @Transactional
    @Query("""
            UPDATE Play p SET p.replayId = :replayId, p.replayBytes = :bytes
            WHERE p.userId = :userId AND p.endedAt = :endedAt AND p.replayId IS NULL
            """)
    int attachReplay(@Param("userId") Long userId, @Param("endedAt") Instant endedAt,
            @Param("replayId") UUID replayId, @Param("bytes") int bytes);
}
