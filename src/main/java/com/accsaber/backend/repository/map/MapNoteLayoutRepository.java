package com.accsaber.backend.repository.map;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapNoteLayout;

public interface MapNoteLayoutRepository extends JpaRepository<MapNoteLayout, UUID> {

    interface UnratedLayout {

        MapNoteLayout getLayout();

        MapDifficulty getMapDifficulty();
    }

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

    @Query("""
            SELECT l AS layout, d AS mapDifficulty FROM MapNoteLayout l
            JOIN MapDifficulty d ON d.id = l.mapDifficultyId
            JOIN FETCH d.map
            WHERE l.difficulties IS NULL
              AND d.active = true
              AND d.status IN (com.accsaber.backend.model.entity.map.MapDifficultyStatus.RANKED,
                               com.accsaber.backend.model.entity.map.MapDifficultyStatus.CAMPAIGN)
            ORDER BY random()
            LIMIT 50
            """)
    List<UnratedLayout> findSomeWithoutDifficulties();
}
