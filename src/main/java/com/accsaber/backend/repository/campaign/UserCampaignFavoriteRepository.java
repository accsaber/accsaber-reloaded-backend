package com.accsaber.backend.repository.campaign;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.accsaber.backend.model.entity.campaign.UserCampaignFavorite;

public interface UserCampaignFavoriteRepository
        extends JpaRepository<UserCampaignFavorite, UserCampaignFavorite.Key> {

    @Query("SELECT f.campaignId FROM UserCampaignFavorite f WHERE f.userId = :userId AND f.campaignId IN :campaignIds")
    Set<UUID> findFavoriteIds(@Param("userId") Long userId, @Param("campaignIds") Collection<UUID> campaignIds);

    @Modifying
    @Query(value = """
            INSERT INTO user_campaign_favorites (user_id, campaign_id)
            VALUES (:userId, :campaignId)
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    void favorite(@Param("userId") Long userId, @Param("campaignId") UUID campaignId);
}
