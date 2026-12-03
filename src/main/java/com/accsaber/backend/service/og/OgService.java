package com.accsaber.backend.service.og;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.model.dto.response.milestone.LevelResponse;
import com.accsaber.backend.model.entity.campaign.Campaign;
import com.accsaber.backend.model.entity.campaign.CampaignStatus;
import com.accsaber.backend.model.entity.map.Difficulty;
import com.accsaber.backend.model.entity.map.Map;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapDifficultyStatus;
import com.accsaber.backend.model.entity.map.VoteType;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.model.entity.user.UserCategoryStatistics;
import com.accsaber.backend.repository.campaign.CampaignDifficultyRepository;
import com.accsaber.backend.repository.campaign.CampaignRepository;
import com.accsaber.backend.repository.map.MapDifficultyComplexityRepository;
import com.accsaber.backend.repository.map.MapDifficultyRepository;
import com.accsaber.backend.repository.map.MapDifficultyStatisticsRepository;
import com.accsaber.backend.repository.map.MapRepository;
import com.accsaber.backend.repository.map.StaffMapVoteRepository;
import com.accsaber.backend.repository.user.UserCategoryStatisticsRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.service.milestone.LevelService;
import com.accsaber.backend.util.Rounding;
import com.accsaber.backend.util.Texts;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OgService {

    private static final String SITE_NAME = "AccSaber";

    @Value("${accsaber.domains}")
    private final List<String> domains;

    private String baseUrl() {
        return "https://" + domains.get(0);
    }

    private final UserRepository userRepository;
    private final UserCategoryStatisticsRepository statisticsRepository;
    private final MapRepository mapRepository;
    private final MapDifficultyRepository difficultyRepository;
    private final MapDifficultyComplexityRepository complexityRepository;
    private final MapDifficultyStatisticsRepository diffStatsRepository;
    private final CampaignRepository campaignRepository;
    private final CampaignDifficultyRepository campaignDifficultyRepository;
    private final StaffMapVoteRepository voteRepository;
    private final LevelService levelService;

    public String buildPlayerOg(Long userId) {
        User user = userRepository.findByIdAndActiveTrue(userId).orElse(null);
        if (user == null) {
            return buildDefaultHtml(baseUrl() + "/players/" + userId);
        }

        String url = baseUrl() + "/players/" + userId;
        String image = user.getAvatarUrl();
        String title = user.getName() + " | " + SITE_NAME;
        String description = user.getName();

        UserCategoryStatistics stats = statisticsRepository
                .findByUser_IdAndCategory_CodeAndActiveTrue(userId, "overall").orElse(null);

        if (stats != null) {
            title = user.getName() + " - #" + stats.getRanking() + " | " + SITE_NAME;

            StringBuilder desc = new StringBuilder();
            desc.append("#").append(stats.getRanking()).append(" Global");
            if (user.getCountry() != null && stats.getCountryRanking() != null) {
                desc.append(" / ").append(user.getCountry().toUpperCase())
                        .append(" #").append(stats.getCountryRanking());
            }
            desc.append("\nAccSaber Points: ")
                    .append(Rounding.round(stats.getAp(), 2)).append(" AP");
            if (stats.getAverageAcc() != null) {
                Double acc = Rounding.round((stats.getAverageAcc() * (double) (100)), 2);
                desc.append("\nAverage Accuracy: ").append(acc).append("%");
            }
            desc.append("\nRanked Plays: ").append(stats.getRankedPlays());

            LevelResponse level = levelService.calculateLevel(user.getTotalXp());
            if (level != null) {
                desc.append("\nLevel: ").append(level.getLevel());
                if (level.getTitle() != null && !level.getTitle().isBlank()) {
                    desc.append(" (").append(level.getTitle()).append(")");
                }
            }

            description = desc.toString();
        }

        return buildHtml("profile", title, description, image, url);
    }

    public String buildMapOg(String mapIdOrCode, UUID legacyDifficultyId,
            Difficulty difficulty, String characteristic) {
        Map map = resolveMap(mapIdOrCode);
        if (map == null) {
            return buildDefaultHtml(baseUrl() + "/maps/" + mapIdOrCode);
        }

        String canonical = map.getBeatsaverCode() != null ? map.getBeatsaverCode() : map.getId().toString();
        String url = baseUrl() + "/maps/" + canonical;
        String image = cover(map);

        MapDifficulty diff = resolveDifficulty(map, legacyDifficultyId, difficulty, characteristic);

        String title = map.getSongAuthor() + " - " + map.getSongName() + " | " + SITE_NAME;
        StringBuilder desc = new StringBuilder("Mapped by ").append(map.getMapAuthor());

        if (diff != null) {
            title = title(diff);
            desc.append("\n").append(difficultyLine(diff));

            complexityRepository.findByMapDifficultyIdAndActiveTrue(diff.getId())
                    .ifPresent(c -> desc.append("\nComplexity: ")
                            .append(Rounding.round(c.getComplexity(), 2)));

            diffStatsRepository.findByMapDifficultyIdAndActiveTrue(diff.getId())
                    .ifPresent(s -> {
                        long max = (long) Rounding.round(s.getMaxAp(), 0);
                        long avg = (long) Rounding.round(s.getAverageAp(), 0);
                        desc.append("\nMax/Avg AP: ").append(max).append(" / ").append(avg);
                        desc.append("\n").append(s.getTotalScores()).append(" scores");
                    });
        }

        return buildHtml("website", title, desc.toString(), image, url);
    }

    public String buildHubOg(String ref, Difficulty difficulty, String characteristic) {
        MapDifficulty diff = resolveHubDifficulty(ref, difficulty, characteristic);
        if (diff == null) {
            return buildDefaultHtml(baseUrl() + "/ranked-queue/" + ref);
        }
        boolean rejected = diff.getDeactivatedAt() != null;
        StringBuilder desc = new StringBuilder("Mapped by ").append(diff.getMap().getMapAuthor())
                .append("\n").append(difficultyLine(diff))
                .append("\n").append(hubStatus(diff.getStatus(), rejected));
        String reason = rejected ? Texts.trimToNull(diff.getDeactivationReason()) : null;
        if (reason != null) {
            desc.append(": ").append(reason);
        }
        if (!rejected && diff.getStatus() != MapDifficultyStatus.SUGGESTED) {
            desc.append("\n").append(rankVotes(diff.getId()));
        }
        return buildHtml("website", title(diff), desc.toString(), cover(diff.getMap()),
                baseUrl() + "/ranked-queue/" + diff.getId());
    }

    private MapDifficulty resolveHubDifficulty(String ref, Difficulty difficulty, String characteristic) {
        Optional<UUID> id;
        try {
            id = Optional.of(UUID.fromString(ref));
        } catch (IllegalArgumentException notAnId) {
            id = difficulty == null ? Optional.empty()
                    : difficultyRepository.findHubDifficultyIds(ref, difficulty, characteristic,
                            PageRequest.of(0, 1)).stream().findFirst();
        }
        return id.flatMap(difficultyRepository::findCommentable).orElse(null);
    }

    private String rankVotes(UUID difficultyId) {
        long up = 0;
        long down = 0;
        for (Object[] row : voteRepository.countRankVotesByDifficultyIds(List.of(difficultyId))) {
            long count = ((Number) row[2]).longValue();
            if (row[1] == VoteType.UPVOTE) {
                up = count;
            } else if (row[1] == VoteType.DOWNVOTE) {
                down = count;
            }
        }
        return "▲ " + up + " / ▼ " + down;
    }

    private static String hubStatus(MapDifficultyStatus status, boolean rejected) {
        boolean pending = status == MapDifficultyStatus.SUGGESTED || status == MapDifficultyStatus.QUEUE;
        if (rejected) {
            return pending ? "Rejected" : "Removed from ranking";
        }
        return switch (status) {
            case SUGGESTED -> "Suggested for ranking";
            case QUEUE -> "In queue";
            case QUALIFIED -> "Qualified";
            default -> "Ranked";
        };
    }

    private static String title(MapDifficulty diff) {
        return diff.getMap().getSongAuthor() + " - " + diff.getMap().getSongName() + " ["
                + diff.getDifficulty().getLabel() + "] | " + SITE_NAME;
    }

    private static String difficultyLine(MapDifficulty diff) {
        String label = diff.getDifficulty().getLabel();
        return diff.getCategory() == null ? label : label + " \u00b7 " + diff.getCategory().getName();
    }

    private static String cover(Map map) {
        return map.getCdnCoverUrl() != null ? map.getCdnCoverUrl() : map.getCoverUrl();
    }

    public String buildCampaignOg(String campaignIdOrSlug) {
        Campaign campaign = resolveCampaign(campaignIdOrSlug);
        if (campaign == null || campaign.getStatus() == CampaignStatus.DRAFT) {
            return buildDefaultHtml(baseUrl() + "/campaigns/" + campaignIdOrSlug);
        }

        String url = baseUrl() + "/campaigns/" + campaign.getSlug();
        String image = campaign.getIconUrl() != null ? campaign.getIconUrl() : campaign.getBackgroundUrl();
        String title = campaign.getName() + " | " + SITE_NAME;

        StringBuilder desc = new StringBuilder();
        String creatorName = campaign.getCreatorAlias() != null && !campaign.getCreatorAlias().isBlank()
                ? campaign.getCreatorAlias()
                : campaign.getCreator() != null ? campaign.getCreator().getName() : null;
        if (creatorName != null) {
            desc.append("Created by ").append(creatorName);
        }
        if (campaign.getSummary() != null && !campaign.getSummary().isBlank()) {
            if (!desc.isEmpty()) {
                desc.append("\n");
            }
            desc.append(campaign.getSummary());
        }

        long mapCount = campaignDifficultyRepository
                .countByCampaign_IdAndBarrierFalseAndActiveTrue(campaign.getId());
        if (!desc.isEmpty()) {
            desc.append("\n");
        }
        desc.append(mapCount).append(mapCount == 1 ? " map" : " maps");
        if (campaign.getStatus() == CampaignStatus.CURATED) {
            desc.append(" · Curated");
        }
        if (campaign.isOfficial()) {
            desc.append(" · Official");
        }
        desc.append("\n▲ ").append(campaign.getTotalUpvotes())
                .append(" / ▼ ").append(campaign.getTotalDownvotes());

        return buildHtml("website", title, desc.toString(), image, url);
    }

    private Campaign resolveCampaign(String campaignIdOrSlug) {
        if (campaignIdOrSlug == null || campaignIdOrSlug.isBlank()) {
            return null;
        }
        try {
            UUID id = UUID.fromString(campaignIdOrSlug);
            Campaign byId = campaignRepository.findByIdAndActiveTrue(id).orElse(null);
            if (byId != null) {
                return byId;
            }
        } catch (IllegalArgumentException ignored) {
        }
        return campaignRepository.findBySlugAndActiveTrue(campaignIdOrSlug).orElse(null);
    }

    private Map resolveMap(String mapIdOrCode) {
        if (mapIdOrCode == null || mapIdOrCode.isBlank()) {
            return null;
        }
        try {
            UUID id = UUID.fromString(mapIdOrCode);
            Map byId = mapRepository.findByIdAndActiveTrue(id).orElse(null);
            if (byId != null) {
                return byId;
            }
        } catch (IllegalArgumentException ignored) {
        }
        List<Map> byCode = mapRepository.findActiveByBeatsaverCodeLatestFirst(
                mapIdOrCode, PageRequest.of(0, 1));
        return byCode.isEmpty() ? null : byCode.get(0);
    }

    private MapDifficulty resolveDifficulty(Map map, UUID legacyDifficultyId,
            Difficulty difficulty, String characteristic) {
        if (legacyDifficultyId != null) {
            MapDifficulty d = difficultyRepository.findByIdAndActiveTrue(legacyDifficultyId).orElse(null);
            if (d != null && d.getMap().getId().equals(map.getId())) {
                return d;
            }
        }
        List<MapDifficulty> all = difficultyRepository.findByMapIdAndActiveTrue(map.getId());
        if (difficulty != null) {
            List<MapDifficulty> filtered = all.stream()
                    .filter(d -> d.getDifficulty() == difficulty)
                    .toList();
            if (characteristic != null && !characteristic.isBlank()) {
                filtered = filtered.stream()
                        .filter(d -> characteristic.equalsIgnoreCase(d.getCharacteristic()))
                        .toList();
            }
            if (!filtered.isEmpty()) {
                return filtered.stream()
                        .filter(d -> d.getStatus() == MapDifficultyStatus.RANKED)
                        .findFirst()
                        .orElse(filtered.get(0));
            }
        }
        return all.stream()
                .filter(d -> d.getStatus() == MapDifficultyStatus.RANKED)
                .findFirst()
                .orElse(all.isEmpty() ? null : all.get(0));
    }

    private String buildDefaultHtml(String url) {
        return buildHtml("website", SITE_NAME, "Accuracy-based Beat Saber leaderboards", null, url);
    }

    private String buildHtml(String type, String title, String description, String image, String url) {
        String safeTitle = escapeHtml(title);
        String safeDesc = escapeHtml(description);
        StringBuilder sb = new StringBuilder("<!DOCTYPE html><html><head>");
        sb.append("<meta property=\"og:type\" content=\"").append(type).append("\"/>");
        sb.append("<meta property=\"og:site_name\" content=\"").append(SITE_NAME).append("\"/>");
        sb.append("<meta property=\"og:title\" content=\"").append(safeTitle).append("\"/>");
        sb.append("<meta property=\"og:description\" content=\"").append(safeDesc).append("\"/>");
        if (image != null) {
            sb.append("<meta property=\"og:image\" content=\"").append(escapeHtml(image)).append("\"/>");
        }
        sb.append("<meta property=\"og:url\" content=\"").append(escapeHtml(url)).append("\"/>");
        sb.append("<meta name=\"twitter:card\" content=\"summary\"/>");
        sb.append("<meta name=\"twitter:title\" content=\"").append(safeTitle).append("\"/>");
        sb.append("<meta name=\"twitter:description\" content=\"").append(safeDesc).append("\"/>");
        if (image != null) {
            sb.append("<meta name=\"twitter:image\" content=\"").append(escapeHtml(image)).append("\"/>");
        }
        sb.append("</head><body></body></html>");
        return sb.toString();
    }

    private String escapeHtml(String s) {
        if (s == null)
            return "";
        return s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
