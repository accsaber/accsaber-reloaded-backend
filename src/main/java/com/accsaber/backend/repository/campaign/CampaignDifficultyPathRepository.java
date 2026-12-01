package com.accsaber.backend.repository.campaign;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.accsaber.backend.model.entity.campaign.CampaignDifficultyPath;

public interface CampaignDifficultyPathRepository extends JpaRepository<CampaignDifficultyPath, UUID> {

    List<CampaignDifficultyPath> findByCampaignDifficulty_IdAndActiveTrue(UUID campaignDifficultyId);

    List<CampaignDifficultyPath> findByCampaignDifficulty_Campaign_IdAndActiveTrue(UUID campaignId);

    List<CampaignDifficultyPath> findByCampaignDifficulty_Campaign_IdInAndActiveTrue(
            Collection<UUID> campaignIds);

    @Modifying
    @Query("delete from CampaignDifficultyPath p where p.campaignDifficulty.id = :difficultyId")
    int deleteAllByCampaignDifficultyId(@Param("difficultyId") UUID difficultyId);

    @Modifying
    @Query("delete from CampaignDifficultyPath p where p.campaignDifficulty.id = :difficultyId or p.comesFromCampaignDifficulty.id = :difficultyId")
    int deleteAllTouching(@Param("difficultyId") UUID difficultyId);

    @Modifying
    @Query(value = """
            UPDATE campaign_difficulty_paths p
            SET color = :color
            FROM unnest(CAST(:toIds AS uuid[]), CAST(:fromIds AS uuid[])) AS c(to_id, from_id)
            JOIN campaign_difficulties cd ON cd.id = c.to_id
            WHERE cd.campaign_id = :campaignId
              AND cd.active = true
              AND p.active = true
              AND p.campaign_difficulty_id = c.to_id
              AND p.comes_from_campaign_difficulty_id = c.from_id
            """, nativeQuery = true)
    int colorConnections(@Param("campaignId") UUID campaignId, @Param("toIds") UUID[] toIds,
            @Param("fromIds") UUID[] fromIds, @Param("color") String color);
}
