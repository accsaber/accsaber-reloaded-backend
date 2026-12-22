package com.accsaber.backend.repository.map;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapNoteLayout;

public interface MapNoteLayoutRepository extends JpaRepository<MapNoteLayout, UUID> {

    @Query("""
            SELECT d FROM MapDifficulty d
            JOIN FETCH d.map
            WHERE d.active = true
              AND d.status IN (com.accsaber.backend.model.entity.map.MapDifficultyStatus.RANKED,
                               com.accsaber.backend.model.entity.map.MapDifficultyStatus.CAMPAIGN)
              AND NOT EXISTS (SELECT 1 FROM MapNoteLayout l WHERE l.mapDifficultyId = d.id AND l.tempo IS NOT NULL)
            ORDER BY random()
            LIMIT 50
            """)
    List<MapDifficulty> findSomeWithIncompleteLayout();
}
