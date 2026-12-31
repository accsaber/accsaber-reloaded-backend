package com.accsaber.backend.repository.map;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.accsaber.backend.model.entity.map.Difficulty;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.model.entity.map.MapDifficultyStatus;

public interface MapDifficultyRepository extends JpaRepository<MapDifficulty, UUID> {

        Optional<MapDifficulty> findByIdAndActiveTrue(UUID id);

        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("SELECT d FROM MapDifficulty d WHERE d.id = :id AND d.active = true")
        Optional<MapDifficulty> findActiveForUpdate(@Param("id") UUID id);

        @Query("""
                        SELECT d.id FROM MapDifficulty d
                        WHERE d.map.beatsaverCode = :beatsaverCode AND d.difficulty = :difficulty
                        AND (CAST(:characteristic AS string) IS NULL
                             OR LOWER(d.characteristic) = LOWER(CAST(:characteristic AS string)))
                        AND (d.deactivatedAt IS NOT NULL OR (d.active = true
                             AND d.status <> com.accsaber.backend.model.entity.map.MapDifficultyStatus.CAMPAIGN))
                        ORDER BY CASE WHEN d.deactivatedAt IS NOT NULL THEN 2
                                      WHEN d.status = com.accsaber.backend.model.entity.map.MapDifficultyStatus.RANKED THEN 1
                                      ELSE 0 END,
                                 d.deactivatedAt DESC, d.createdAt DESC
                        """)
        List<UUID> findHubDifficultyIds(@Param("beatsaverCode") String beatsaverCode,
                        @Param("difficulty") Difficulty difficulty, @Param("characteristic") String characteristic,
                        Pageable pageable);

        default Optional<MapDifficulty> findCommentable(UUID id) {
                return findById(id)
                                .filter(difficulty -> difficulty.getDeactivatedAt() != null || (difficulty.isActive()
                                                && difficulty.getStatus() != MapDifficultyStatus.CAMPAIGN));
        }

        default MapDifficulty requireCommentable(UUID id) {
                return findCommentable(id).orElseThrow(() -> new ResourceNotFoundException("MapDifficulty", id));
        }

        @Query("""
                        SELECT d FROM MapDifficulty d
                        JOIN FETCH d.map m
                        WHERE (d.category.id = :categoryId OR (:categoryId IS NULL AND d.category.countForOverall = true))
                        AND d.status IN :statuses AND d.active = true
                        """)
        List<MapDifficulty> findPlaylistDifficulties(
                        @Param("categoryId") UUID categoryId,
                        @Param("statuses") List<MapDifficultyStatus> statuses,
                        Sort sort);

        @Query("""
                        SELECT d FROM MapDifficulty d
                        JOIN FETCH d.map
                        JOIN FETCH d.category c
                        JOIN FETCH c.scoreCurve
                        JOIN FETCH c.weightCurve
                        WHERE d.id = :id AND d.active = true
                        """)
        Optional<MapDifficulty> findByIdAndActiveTrueWithCategory(@Param("id") UUID id);

        @Query("""
                        SELECT d FROM MapDifficulty d
                        JOIN FETCH d.category c
                        JOIN FETCH c.scoreCurve
                        JOIN FETCH c.weightCurve
                        WHERE d.id IN :ids AND d.active = true
                        """)
        List<MapDifficulty> findAllByIdInAndActiveTrueWithCategory(@Param("ids") List<UUID> ids);

        @Query("""
                        SELECT d FROM MapDifficulty d
                        JOIN FETCH d.map
                        LEFT JOIN FETCH d.category
                        WHERE d.id IN :ids AND d.active = true
                        """)
        List<MapDifficulty> findAllByIdInAndActiveTrueWithMapAndCategory(@Param("ids") List<UUID> ids);

        @Query("""
                        SELECT d FROM MapDifficulty d
                        JOIN FETCH d.map
                        LEFT JOIN FETCH d.category
                        WHERE d.id = :id AND d.active = true
                        """)
        Optional<MapDifficulty> findByIdAndActiveTrueWithMapAndCategory(@Param("id") UUID id);

        @Query("""
                        SELECT d FROM MapDifficulty d
                        JOIN FETCH d.map
                        JOIN FETCH d.category c
                        JOIN FETCH c.scoreCurve
                        JOIN FETCH c.weightCurve
                        WHERE d.status = :status AND d.active = true
                        """)
        List<MapDifficulty> findByStatusAndActiveTrueWithCategory(@Param("status") MapDifficultyStatus status);

        @Query("""
                        SELECT d FROM MapDifficulty d
                        JOIN FETCH d.map
                        WHERE d.metadata.notes IS NULL AND d.active = true
                        """)
        List<MapDifficulty> findActiveMissingMetadata();

        List<MapDifficulty> findByMapIdAndActiveTrue(UUID mapId);

        Optional<MapDifficulty> findByMapIdAndDifficultyAndCharacteristicAndActiveTrue(
                        UUID mapId, Difficulty difficulty, String characteristic);

        List<MapDifficulty> findByBatch_IdAndActiveTrue(UUID batchId);

        List<MapDifficulty> findByBatch_IdInAndActiveTrue(Collection<UUID> batchIds);

        @Query("SELECT d.id FROM MapDifficulty d WHERE d.complexityPinned = true AND d.active = true")
        List<UUID> findPinnedDifficultyIds();

        @Query("""
                        SELECT d FROM MapDifficulty d
                        JOIN FETCH d.category c
                        JOIN FETCH c.scoreCurve
                        JOIN FETCH c.weightCurve
                        WHERE d.batch.id = :batchId AND d.active = true
                        """)
        List<MapDifficulty> findByBatchIdAndActiveTrueWithCategory(@Param("batchId") UUID batchId);

        @Query("""
                        SELECT d FROM MapDifficulty d
                        WHERE d.blLeaderboardId = CAST(:leaderboardId AS string)
                           OR d.id IN (
                                SELECT a.mapDifficulty.id FROM MapDifficultyLeaderboardAlias a
                                WHERE a.blLeaderboardId = CAST(:leaderboardId AS string))
                        """)
        Optional<MapDifficulty> findByBlLeaderboardId(@Param("leaderboardId") String leaderboardId);

        @Query("""
                        SELECT d FROM MapDifficulty d
                        WHERE d.ssLeaderboardId = CAST(:leaderboardId AS string)
                           OR d.id IN (
                                SELECT a.mapDifficulty.id FROM MapDifficultyLeaderboardAlias a
                                WHERE a.ssLeaderboardId = CAST(:leaderboardId AS string))
                        """)
        Optional<MapDifficulty> findBySsLeaderboardId(@Param("leaderboardId") String leaderboardId);

        List<MapDifficulty> findByStatusAndActiveTrue(MapDifficultyStatus status);

        @Query("""
                        SELECT d.blLeaderboardId FROM MapDifficulty d
                        WHERE d.map.id = :mapId AND d.active = true AND d.blLeaderboardId IS NOT NULL
                        ORDER BY d.blLeaderboardId ASC
                        """)
        List<String> findBlLeaderboardIdsByMapId(@Param("mapId") UUID mapId);

        @Query("""
                        SELECT d FROM MapDifficulty d
                        WHERE d.map.id IN :mapIds AND d.active = true
                        AND (:categoryId IS NULL OR d.category.id = :categoryId)
                        AND ((:status IS NULL AND d.status NOT IN (com.accsaber.backend.model.entity.map.MapDifficultyStatus.CAMPAIGN, com.accsaber.backend.model.entity.map.MapDifficultyStatus.SUGGESTED))
                             OR d.status = :status)
                        """)
        List<MapDifficulty> findByMapIdsWithFilters(
                        @Param("mapIds") List<UUID> mapIds,
                        @Param("categoryId") UUID categoryId,
                        @Param("status") MapDifficultyStatus status);

        @Query("""
                        SELECT d.id, d.map.songHash, d.map.songName, d.map.songSubName, d.difficulty, c.complexity, d.category.code, d.ssLeaderboardId, d.blLeaderboardId, d.rankedAt
                        FROM MapDifficulty d
                        LEFT JOIN MapDifficultyComplexity c ON c.mapDifficulty = d AND c.active = true
                        WHERE d.status = com.accsaber.backend.model.entity.map.MapDifficultyStatus.RANKED
                        AND d.active = true
                        ORDER BY d.map.songHash, d.difficulty
                        """)
        List<Object[]> findAllRankedWithComplexity();

        @Query("""
                        SELECT d, c.complexity FROM MapDifficulty d
                        JOIN MapDifficultyComplexity c ON c.mapDifficulty = d AND c.active = true
                        JOIN FETCH d.map
                        JOIN FETCH d.category cat
                        LEFT JOIN FETCH cat.scoreCurve
                        WHERE d.status = com.accsaber.backend.model.entity.map.MapDifficultyStatus.RANKED
                          AND d.active = true
                          AND (:categoryId IS NULL OR cat.id = :categoryId)
                          AND c.complexity BETWEEN :minComplexity AND :maxComplexity
                        ORDER BY d.id
                        """)
        List<Object[]> findRankedWithComplexityInRange(
                        @Param("categoryId") UUID categoryId,
                        @Param("minComplexity") Double minComplexity,
                        @Param("maxComplexity") Double maxComplexity);

        @Query(value = """
                        SELECT d FROM MapDifficulty d
                        LEFT JOIN MapDifficultyComplexity c ON c.mapDifficulty = d AND c.active = true
                        LEFT JOIN MapDifficultyStatistics mds ON mds.mapDifficulty = d AND mds.active = true
                        WHERE ((:active = true AND d.active = true)
                             OR (:active = false AND d.deactivatedAt IS NOT NULL))
                        AND (:categoryId IS NULL OR d.category.id = :categoryId)
                        AND (:batchId IS NULL OR d.batch.id = :batchId)
                        AND ((:statuses IS NULL AND d.status NOT IN (com.accsaber.backend.model.entity.map.MapDifficultyStatus.CAMPAIGN, com.accsaber.backend.model.entity.map.MapDifficultyStatus.SUGGESTED))
                             OR d.status IN :statuses)
                        AND (:complexityMin IS NULL OR c.complexity >= :complexityMin)
                        AND (:complexityMax IS NULL OR c.complexity <= :complexityMax)
                        AND (:excludeUserId IS NULL OR NOT EXISTS (
                                SELECT 1 FROM Score s
                                WHERE s.mapDifficulty = d AND s.user.id = :excludeUserId AND s.active = true))
                        """, countQuery = """
                        SELECT COUNT(d) FROM MapDifficulty d
                        LEFT JOIN MapDifficultyComplexity c ON c.mapDifficulty = d AND c.active = true
                        LEFT JOIN MapDifficultyStatistics mds ON mds.mapDifficulty = d AND mds.active = true
                        WHERE ((:active = true AND d.active = true)
                             OR (:active = false AND d.deactivatedAt IS NOT NULL))
                        AND (:categoryId IS NULL OR d.category.id = :categoryId)
                        AND (:batchId IS NULL OR d.batch.id = :batchId)
                        AND ((:statuses IS NULL AND d.status NOT IN (com.accsaber.backend.model.entity.map.MapDifficultyStatus.CAMPAIGN, com.accsaber.backend.model.entity.map.MapDifficultyStatus.SUGGESTED))
                             OR d.status IN :statuses)
                        AND (:complexityMin IS NULL OR c.complexity >= :complexityMin)
                        AND (:complexityMax IS NULL OR c.complexity <= :complexityMax)
                        AND (:excludeUserId IS NULL OR NOT EXISTS (
                                SELECT 1 FROM Score s
                                WHERE s.mapDifficulty = d AND s.user.id = :excludeUserId AND s.active = true))
                        """)
        Page<MapDifficulty> findWithComplexityFilters(
                        @Param("categoryId") UUID categoryId,
                        @Param("active") boolean active,
                        @Param("batchId") UUID batchId,
                        @Param("statuses") Collection<MapDifficultyStatus> statuses,
                        @Param("complexityMin") Double complexityMin,
                        @Param("complexityMax") Double complexityMax,
                        @Param("excludeUserId") Long excludeUserId,
                        Pageable pageable);

        @Query(value = """
                        SELECT d FROM MapDifficulty d
                        LEFT JOIN MapDifficultyComplexity c ON c.mapDifficulty = d AND c.active = true
                        LEFT JOIN MapDifficultyStatistics mds ON mds.mapDifficulty = d AND mds.active = true
                        WHERE ((:active = true AND d.active = true)
                             OR (:active = false AND d.deactivatedAt IS NOT NULL))
                        AND (:categoryId IS NULL OR d.category.id = :categoryId)
                        AND (:batchId IS NULL OR d.batch.id = :batchId)
                        AND ((:statuses IS NULL AND d.status NOT IN (com.accsaber.backend.model.entity.map.MapDifficultyStatus.CAMPAIGN, com.accsaber.backend.model.entity.map.MapDifficultyStatus.SUGGESTED))
                             OR d.status IN :statuses)
                        AND (:complexityMin IS NULL OR c.complexity >= :complexityMin)
                        AND (:complexityMax IS NULL OR c.complexity <= :complexityMax)
                        AND (:excludeUserId IS NULL OR NOT EXISTS (
                                SELECT 1 FROM Score s
                                WHERE s.mapDifficulty = d AND s.user.id = :excludeUserId AND s.active = true))
                        AND (search_normalize(d.map.songName) LIKE CONCAT('%', search_normalize(CAST(:search AS string)), '%')
                        OR search_normalize(d.map.songSubName) LIKE CONCAT('%', search_normalize(CAST(:search AS string)), '%')
                        OR search_normalize(d.map.songAuthor) LIKE CONCAT('%', search_normalize(CAST(:search AS string)), '%')
                        OR search_normalize(d.map.mapAuthor) LIKE CONCAT('%', search_normalize(CAST(:search AS string)), '%'))
                        """, countQuery = """
                        SELECT COUNT(d) FROM MapDifficulty d
                        LEFT JOIN MapDifficultyComplexity c ON c.mapDifficulty = d AND c.active = true
                        LEFT JOIN MapDifficultyStatistics mds ON mds.mapDifficulty = d AND mds.active = true
                        WHERE ((:active = true AND d.active = true)
                             OR (:active = false AND d.deactivatedAt IS NOT NULL))
                        AND (:categoryId IS NULL OR d.category.id = :categoryId)
                        AND (:batchId IS NULL OR d.batch.id = :batchId)
                        AND ((:statuses IS NULL AND d.status NOT IN (com.accsaber.backend.model.entity.map.MapDifficultyStatus.CAMPAIGN, com.accsaber.backend.model.entity.map.MapDifficultyStatus.SUGGESTED))
                             OR d.status IN :statuses)
                        AND (:complexityMin IS NULL OR c.complexity >= :complexityMin)
                        AND (:complexityMax IS NULL OR c.complexity <= :complexityMax)
                        AND (:excludeUserId IS NULL OR NOT EXISTS (
                                SELECT 1 FROM Score s
                                WHERE s.mapDifficulty = d AND s.user.id = :excludeUserId AND s.active = true))
                        AND (search_normalize(d.map.songName) LIKE CONCAT('%', search_normalize(CAST(:search AS string)), '%')
                        OR search_normalize(d.map.songSubName) LIKE CONCAT('%', search_normalize(CAST(:search AS string)), '%')
                        OR search_normalize(d.map.songAuthor) LIKE CONCAT('%', search_normalize(CAST(:search AS string)), '%')
                        OR search_normalize(d.map.mapAuthor) LIKE CONCAT('%', search_normalize(CAST(:search AS string)), '%'))
                        """)
        Page<MapDifficulty> findWithComplexityFiltersWithSearch(
                        @Param("categoryId") UUID categoryId,
                        @Param("active") boolean active,
                        @Param("batchId") UUID batchId,
                        @Param("statuses") Collection<MapDifficultyStatus> statuses,
                        @Param("complexityMin") Double complexityMin,
                        @Param("complexityMax") Double complexityMax,
                        @Param("excludeUserId") Long excludeUserId,
                        @Param("search") String search,
                        Pageable pageable);

        @Query("""
                        SELECT d FROM MapDifficulty d
                        JOIN FETCH d.map
                        WHERE d.active = true
                        AND (:categoryId IS NULL OR d.category.id = :categoryId)
                        AND EXISTS (
                                SELECT 1 FROM Score s
                                WHERE s.mapDifficulty = d AND s.user.id = :userId AND s.active = true
                                AND s.ap >= :apMin)
                        """)
        List<MapDifficulty> findWithUserScoreAboveAp(
                        @Param("userId") Long userId,
                        @Param("apMin") Double apMin,
                        @Param("categoryId") UUID categoryId);

        long countByImportedByAndStatusAndActiveTrue(Long importedBy, MapDifficultyStatus status);

        boolean existsByIdAndBatch_Id(UUID id, UUID batchId);

        boolean existsByIdAndRankedAtGreaterThanEqualAndRankedAtBefore(UUID id, java.time.Instant rankedAfter,
                        java.time.Instant rankedBefore);
}
