package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.accsaber.backend.exception.ConflictException;
import com.accsaber.backend.repository.campaign.UserCampaignScoreRepository;
import com.accsaber.backend.repository.clan.war.ClanWarHitRepository;
import com.accsaber.backend.repository.clan.war.ClanWarRepository;
import com.accsaber.backend.repository.milestone.UserMilestoneLinkRepository;
import com.accsaber.backend.repository.mission.UserMissionRepository;
import com.accsaber.backend.repository.score.ScoreRepository;
import com.accsaber.backend.service.item.ItemAwardService;

@ExtendWith(MockitoExtension.class)
class ScoreDeletionServiceTest {

    private static final Long PLAYER = 76561190000000802L;
    private static final UUID DIFFICULTY = UUID.randomUUID();
    private static final List<UUID> SCORE_IDS = List.of(UUID.randomUUID());

    @Mock
    private ScoreRepository scoreRepository;
    @Mock
    private ClanWarHitRepository warHitRepository;
    @Mock
    private ClanWarRepository warRepository;
    @Mock
    private UserCampaignScoreRepository campaignScoreRepository;
    @Mock
    private UserMilestoneLinkRepository milestoneLinkRepository;
    @Mock
    private UserMissionRepository missionRepository;
    @Mock
    private ItemAwardService itemAwardService;

    @InjectMocks
    private ScoreDeletionService service;

    @BeforeEach
    void seed() {
        when(scoreRepository.findIdsByUserAndDifficulty(PLAYER, DIFFICULTY)).thenReturn(SCORE_IDS);
    }

    @Test
    void keepsAScoreThatCountedInAClanWar() {
        when(warHitRepository.existsByAttackerScore_IdInOrVictimScore_IdIn(SCORE_IDS, SCORE_IDS)).thenReturn(true);

        assertRefused("clan war");
    }

    @Test
    void keepsAScoreThatClearedACampaignNode() {
        when(campaignScoreRepository.existsByScore_IdIn(SCORE_IDS)).thenReturn(true);

        assertRefused("campaign node");
    }

    private void assertRefused(String reason) {
        assertThatThrownBy(() -> service.delete(PLAYER, DIFFICULTY))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining(reason);
        verify(scoreRepository, never()).hardDeleteByIds(any());
    }
}
