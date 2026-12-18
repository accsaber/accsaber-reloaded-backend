package com.accsaber.backend.repository.score;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.model.entity.score.Play;

public interface PlayRepository extends JpaRepository<Play, Play.Key> {

    @Modifying
    @Transactional
    @Query(value = """
            INSERT INTO plays (user_id, ended_at, map_difficulty_id, end_type, pauses, finished_time, modifier_ids,
                               cuts, bomb_hits, wall_hits)
            VALUES (:#{#play.userId}, :#{#play.endedAt}, :#{#play.mapDifficultyId}, :#{#play.endType?.name()},
                    :#{#play.pauses}, :#{#play.finishedTime}, :#{#play.modifierIds}, :#{#play.cuts}, :#{#play.bombHits},
                    :#{#play.wallHits})
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    void record(@Param("play") Play play);
}
