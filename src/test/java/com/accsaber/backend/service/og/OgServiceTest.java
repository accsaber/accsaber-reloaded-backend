package com.accsaber.backend.service.og;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;

import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.map.Difficulty;
import com.accsaber.backend.model.entity.map.Map;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapDifficultyStatus;
import com.accsaber.backend.model.entity.map.VoteType;
import com.accsaber.backend.repository.map.MapDifficultyRepository;
import com.accsaber.backend.repository.map.StaffMapVoteRepository;

class OgServiceTest {

    private final MapDifficultyRepository difficulties = mock(MapDifficultyRepository.class);
    private final StaffMapVoteRepository votes = mock(StaffMapVoteRepository.class);
    private final OgService service = new OgService(List.of("accsaber.com"), null, null, null, difficulties, null,
            null, null, null, votes, null);

    private MapDifficulty difficulty(MapDifficultyStatus status) {
        MapDifficulty diff = MapDifficulty.builder().id(UUID.randomUUID()).status(status)
                .difficulty(Difficulty.EXPERT_PLUS)
                .map(Map.builder().songAuthor("Trinix").songName("Too Sweet").mapAuthor("Mapper")
                        .coverUrl("https://cdn/cover.png").build())
                .category(Category.builder().name("Tech Acc").build()).build();
        when(difficulties.findById(diff.getId())).thenReturn(Optional.of(diff));
        when(difficulties.findCommentable(diff.getId())).thenCallRealMethod();
        return diff;
    }

    @Test
    void aQueuedDifficultyShowsItsStatusAndVotes() {
        MapDifficulty diff = difficulty(MapDifficultyStatus.QUEUE);
        when(votes.countRankVotesByDifficultyIds(List.of(diff.getId())))
                .thenReturn(List.<Object[]>of(new Object[] { diff.getId(), VoteType.UPVOTE, 3L }));

        String html = service.buildHubOg(diff.getId().toString(), null, null);

        assertThat(html).contains("content=\"Trinix - Too Sweet [Expert+] | AccSaber\"")
                .contains("Mapped by Mapper\nExpert+ \u00b7 Tech Acc\nIn queue\n▲ 3 / ▼ 0")
                .contains("https://cdn/cover.png")
                .contains("https://accsaber.com/ranked-queue/" + diff.getId());
    }

    @Test
    void aRejectedDifficultyShowsItsReasonAndNoVotes() {
        MapDifficulty diff = difficulty(MapDifficultyStatus.QUEUE);
        diff.setDeactivatedAt(Instant.EPOCH);
        diff.setDeactivationReason("Too hard");
        when(difficulties.findHubDifficultyIds("40e1", Difficulty.EXPERT_PLUS, null, PageRequest.of(0, 1)))
                .thenReturn(List.of(diff.getId()));

        String html = service.buildHubOg("40e1", Difficulty.EXPERT_PLUS, null);

        assertThat(html).contains("Rejected: Too hard").doesNotContain("▲");
    }

    @Test
    void aDifficultyTheHubHidesOrAnUnknownLinkGetsTheSitePreview() {
        MapDifficulty campaign = difficulty(MapDifficultyStatus.CAMPAIGN);
        MapDifficulty inactive = difficulty(MapDifficultyStatus.QUEUE);
        inactive.setActive(false);

        assertThat(service.buildHubOg(campaign.getId().toString(), null, null))
                .contains("content=\"AccSaber\"");
        assertThat(service.buildHubOg(inactive.getId().toString(), null, null))
                .contains("content=\"AccSaber\"");
        assertThat(service.buildHubOg("suggest", null, null)).contains("content=\"AccSaber\"");
    }
}
