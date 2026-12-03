package com.accsaber.backend.service.campaign;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.model.entity.campaign.UserCampaignFavorite;
import com.accsaber.backend.repository.campaign.UserCampaignFavoriteRepository;
import com.accsaber.backend.service.player.DuplicateUserService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class CampaignFavoriteService {

    private final UserCampaignFavoriteRepository favoriteRepository;
    private final CampaignAccess access;
    private final DuplicateUserService duplicateUserService;

    @Transactional
    public void favorite(UUID campaignId, Long playerId) {
        Long userId = duplicateUserService.resolvePrimaryUserId(playerId);
        access.loadVisibleCampaign(campaignId, userId, false);
        favoriteRepository.favorite(userId, campaignId);
    }

    @Transactional
    public void unfavorite(UUID campaignId, Long playerId) {
        favoriteRepository.deleteById(
                new UserCampaignFavorite.Key(duplicateUserService.resolvePrimaryUserId(playerId), campaignId));
    }
}
