package com.accsaber.backend.repository.mission;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.accsaber.backend.model.entity.mission.MapOfTheDay;
import com.accsaber.backend.model.entity.score.Score;

public interface MapOfTheDayRepository extends JpaRepository<MapOfTheDay, LocalDate> {

    @EntityGraph(attributePaths = { "mapDifficulty", "mapDifficulty.map", "mapDifficulty.category", "mission",
            "mission.template" })
    Optional<MapOfTheDay> findByDayAndMissionIsNotNull(LocalDate day);

    @EntityGraph(attributePaths = { "mapDifficulty", "mapDifficulty.map", "mapDifficulty.category", "mission",
            "mission.template" })
    Page<MapOfTheDay> findByDayBeforeAndMissionIsNotNullOrderByDayDesc(LocalDate day, Pageable pageable);

    @EntityGraph(attributePaths = { "mapDifficulty", "mapDifficulty.map", "mapDifficulty.category" })
    List<MapOfTheDay> findByDayAfterOrderByDay(LocalDate day);

    @Query(value = """
            WITH played AS (
                SELECT s.map_difficulty_id
                FROM scores s
                JOIN users u ON u.id = s.user_id AND u.active AND NOT u.banned
                WHERE s.time_set >= :playedSince
                  AND s.supersedes_reason IS DISTINCT FROM 'Campaign attempt'
                GROUP BY s.map_difficulty_id
                HAVING COUNT(DISTINCT s.user_id) >= :minPlayers
            ),
            shown AS (
                SELECT map_difficulty_id, MIN(ABS(day - CAST(:day AS date))) AS days_apart
                FROM maps_of_the_day
                GROUP BY map_difficulty_id
            ),
            category_turns AS (
                SELECT d.category_id, MAX(m.day) AS last_day
                FROM maps_of_the_day m
                JOIN map_difficulties d ON d.id = m.map_difficulty_id
                WHERE m.day < :day
                GROUP BY d.category_id
            )
            SELECT d.id
            FROM map_difficulties d
            JOIN played ON played.map_difficulty_id = d.id
            JOIN categories c ON c.id = d.category_id AND c.active AND c.count_for_overall
            LEFT JOIN shown ON shown.map_difficulty_id = d.id
            LEFT JOIN category_turns turn ON turn.category_id = c.id
            WHERE d.status = 'ranked' AND d.active
            ORDER BY turn.last_day NULLS FIRST, c.id,
                LN(1 - RANDOM()) / POWER(LEAST(COALESCE(shown.days_apart, :repeatDays), :repeatDays), 2) DESC
            LIMIT 1
            """, nativeQuery = true)
    Optional<UUID> pickMap(@Param("day") LocalDate day, @Param("playedSince") Instant playedSince,
            @Param("minPlayers") int minPlayers, @Param("repeatDays") int repeatDays);

    @Query(value = """
            SELECT s FROM MapOfTheDay d
            JOIN d.mission m
            JOIN MissionContribution c ON c.mission = m
            JOIN Score s ON s.user = c.user AND s.mapDifficulty = d.mapDifficulty
            JOIN FETCH s.user
            WHERE d.day = :day
              AND s.id = (
                  SELECT best.id FROM Score best
                  WHERE best.user = c.user
                    AND best.mapDifficulty = d.mapDifficulty
                    AND best.timeSet >= m.assignedAt
                    AND best.timeSet < m.expiresAt
                    AND best.partial = false
                    AND (best.supersedesReason IS NULL OR best.supersedesReason <> 'Campaign attempt')
                  ORDER BY best.score DESC, best.timeSet, best.id
                  LIMIT 1)
            ORDER BY s.score DESC, s.timeSet, s.id
            """, countQuery = """
            SELECT COUNT(c) FROM MapOfTheDay d
            JOIN d.mission m
            JOIN MissionContribution c ON c.mission = m
            WHERE d.day = :day
              AND EXISTS (
                  SELECT 1 FROM Score s
                  WHERE s.user = c.user
                    AND s.mapDifficulty = d.mapDifficulty
                    AND s.timeSet >= m.assignedAt
                    AND s.timeSet < m.expiresAt
                    AND s.partial = false
                    AND (s.supersedesReason IS NULL OR s.supersedesReason <> 'Campaign attempt'))
            """)
    Page<Score> findBestScores(@Param("day") LocalDate day, Pageable pageable);
}
