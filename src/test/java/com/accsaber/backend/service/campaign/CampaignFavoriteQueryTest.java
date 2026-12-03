package com.accsaber.backend.service.campaign;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;

import com.accsaber.backend.PostgresQueryTest;
import com.accsaber.backend.model.entity.campaign.Campaign;
import com.accsaber.backend.model.entity.campaign.CampaignCollaboratorStatus;
import com.accsaber.backend.model.entity.campaign.CampaignStatus;
import com.accsaber.backend.model.entity.campaign.UserCampaignStatus;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.campaign.CampaignRepository;
import com.accsaber.backend.repository.campaign.UserCampaignFavoriteRepository;

import jakarta.persistence.EntityManager;

class CampaignFavoriteQueryTest extends PostgresQueryTest {

    @Autowired
    private EntityManager entityManager;
    @Autowired
    private CampaignRepository campaignRepository;
    @Autowired
    private UserCampaignFavoriteRepository favoriteRepository;

    @Test
    @DisplayName("favorite=true lists only the viewer's favorites, and nothing for an anonymous viewer")
    void favoritesFilterIsPerViewer() {
        User viewer = user(1L);
        User other = user(2L);
        UUID mine = campaign(viewer, "mine");
        UUID theirs = campaign(viewer, "theirs");
        campaign(viewer, "nobody");
        favoriteRepository.favorite(1L, mine);
        favoriteRepository.favorite(1L, mine);
        favoriteRepository.favorite(2L, theirs);
        entityManager.flush();

        assertThat(listFavorites(viewer.getId())).containsExactly(mine);
        assertThat(listFavorites(other.getId())).containsExactly(theirs);
        assertThat(listFavorites(null)).isEmpty();
        assertThat(favoriteRepository.findFavoriteIds(1L, List.of(mine, theirs))).containsExactly(mine);
    }

    private List<UUID> listFavorites(Long viewerId) {
        return campaignRepository.findFiltered(false, List.of(CampaignStatus.PUBLISHED), null, null,
                false, List.of(new UUID(0L, 0L)), CampaignStatus.DRAFT, viewerId, false,
                CampaignCollaboratorStatus.ACCEPTED, null, null, null, true, null,
                UserCampaignStatus.PARTICIPATING, PageRequest.of(0, 10))
                .map(Campaign::getId).getContent();
    }

    private UUID campaign(User creator, String slug) {
        Campaign campaign = Campaign.builder().creator(creator).name(slug).slug(slug)
                .status(CampaignStatus.PUBLISHED).build();
        entityManager.persist(campaign);
        return campaign.getId();
    }

    private User user(long id) {
        User user = User.builder().id(id).name("Player " + id).country("ES").build();
        entityManager.persist(user);
        return user;
    }
}
