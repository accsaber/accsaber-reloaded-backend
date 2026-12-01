package com.accsaber.backend.repository.campaign;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.accsaber.backend.model.entity.campaign.BarrierConditionType;
import com.accsaber.backend.model.entity.campaign.Campaign;
import com.accsaber.backend.model.entity.campaign.CampaignDifficulty;
import com.accsaber.backend.model.entity.campaign.CampaignDifficultyPath;
import com.accsaber.backend.model.entity.campaign.CampaignStatus;
import com.accsaber.backend.model.entity.user.User;

import jakarta.persistence.EntityManager;

@Tag("integration")
@Testcontainers
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class CampaignStyleQueryTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private EntityManager entityManager;
    @Autowired
    private CampaignDifficultyRepository difficultyRepository;
    @Autowired
    private CampaignDifficultyPathRepository pathRepository;

    private Campaign campaign;
    private CampaignDifficulty from;
    private CampaignDifficulty to;
    private CampaignDifficulty foreign;
    private CampaignDifficultyPath path;

    @BeforeEach
    void seed() {
        User creator = User.builder().id(1L).name("Creator").country("ES").build();
        entityManager.persist(creator);
        campaign = campaign(creator, "styles");
        from = node(campaign, 0);
        to = node(campaign, 1);
        foreign = node(campaign(creator, "other"), 0);
        path = CampaignDifficultyPath.builder().campaignDifficulty(to).comesFromCampaignDifficulty(from)
                .color("red").build();
        entityManager.persist(path);
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    void styleOnlyWritesTheFieldsSentAndOnlyInsideTheCampaign() {
        int styled = difficultyRepository.applyStyle(campaign.getId(),
                List.of(from.getId(), to.getId(), foreign.getId()), "", null, 96);

        assertThat(styled).isEqualTo(2);
        CampaignDifficulty styledNode = entityManager.find(CampaignDifficulty.class, from.getId());
        assertThat(styledNode.getBorderColor()).isEmpty();
        assertThat(styledNode.getBorderShape()).isEqualTo("diamond");
        assertThat(styledNode.getSize()).isEqualTo(96);
        assertThat(entityManager.find(CampaignDifficulty.class, foreign.getId()).getSize()).isNull();
    }

    @Test
    void connectionColorMatchesPairsInsideTheCampaign() {
        UUID[] toIds = { to.getId(), foreign.getId() };
        UUID[] fromIds = { from.getId(), from.getId() };

        assertThat(pathRepository.colorConnections(campaign.getId(), toIds, fromIds, "#a21caf")).isEqualTo(1);
        assertThat(entityManager.find(CampaignDifficultyPath.class, path.getId()).getColor()).isEqualTo("#a21caf");
        assertThat(pathRepository.colorConnections(foreign.getCampaign().getId(), toIds, fromIds, "blue")).isZero();
    }

    private Campaign campaign(User creator, String slug) {
        Campaign created = Campaign.builder().creator(creator).name(slug).slug(slug).status(CampaignStatus.DRAFT)
                .build();
        entityManager.persist(created);
        return created;
    }

    private CampaignDifficulty node(Campaign owner, int x) {
        CampaignDifficulty node = CampaignDifficulty.builder().campaign(owner).barrier(true)
                .barrierConditionType(BarrierConditionType.FC).positionX(x)
                .borderColor("blue").borderShape("diamond").build();
        entityManager.persist(node);
        return node;
    }
}
