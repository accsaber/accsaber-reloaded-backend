package com.accsaber.backend.service.coach;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import com.accsaber.backend.exception.ConflictException;
import com.accsaber.backend.exception.ForbiddenException;
import com.accsaber.backend.model.dto.response.common.MapDifficultyRef;
import com.accsaber.backend.model.dto.response.score.CoachingResponse;
import com.accsaber.backend.model.entity.staff.StaffUserStatus;
import com.accsaber.backend.repository.score.PlayRepository;
import com.accsaber.backend.repository.staff.StaffUserRepository;
import com.accsaber.backend.repository.user.UserCategorySkillRepository;
import com.accsaber.backend.security.StaffPrincipals;
import com.accsaber.backend.service.map.NoteDifficultyService;
import com.accsaber.backend.service.player.DuplicateUserService;
import com.accsaber.backend.service.score.NoteMotion;
import com.accsaber.backend.service.score.PlayNotes;
import com.accsaber.backend.service.score.PlayQueryService;
import com.accsaber.backend.service.score.PlayQueryService.PlayedNotes;
import com.accsaber.backend.service.score.ReplayService;
import com.accsaber.backend.service.score.ScoreService;
import com.accsaber.backend.service.supporter.SupporterService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class CoachService {

    private static final double SKILL_REACH = 10;
    private static final PageRequest NEAREST_PLAYERS = PageRequest.of(0, 30);

    private final PlayQueryService playQueryService;
    private final ReplayService replayService;
    private final NoteDifficultyService noteDifficultyService;
    private final PlayRepository playRepository;
    private final UserCategorySkillRepository skillRepository;
    private final DuplicateUserService duplicateUserService;
    private final SupporterService supporterService;
    private final StaffUserRepository staffUserRepository;

    public CoachingResponse coach(Long userId, Instant endedAt, Authentication viewer) {
        return report(userId, endedAt, requireAccess(viewer));
    }

    public CoachingResponse coachAsPlayer(Long userId, Instant endedAt) {
        Long playerId = duplicateUserService.resolvePrimaryUserId(userId);
        return report(playerId, endedAt, playerId);
    }

    private CoachingResponse report(Long userId, Instant endedAt, Long viewerUserId) {
        PlayedNotes played = playQueryService.findPlayedNotes(userId, endedAt, viewerUserId);
        if (played.notes().getFirst().time() == null) {
            throw new ConflictException("This map isn't ready for CoACCh yet, try again in a few minutes");
        }
        MapDifficultyRef map = played.play().map();
        NoteMotion motion = replayService.measure(played).orElse(null);
        return CoachReport.of(new CoachRun(motion != null && motion.leftHanded() ? played.mirrored() : played,
                noteDifficultyService.find(map.id()).orElse(null),
                nearestPlayers(duplicateUserService.resolvePrimaryUserId(userId), map.id(), map.categoryId()), motion));
    }

    private Long requireAccess(Authentication viewer) {
        Long viewerUserId = StaffPrincipals.linkedUserIdOf(viewer);
        if (!StaffPrincipals.isStaff(viewer) && !isSupporterOrStaff(viewerUserId)) {
            throw new ForbiddenException("CoACCh is only for supporters and staff for now");
        }
        return viewerUserId;
    }

    private boolean isSupporterOrStaff(Long userId) {
        return userId != null && (supporterService.isActiveSupporter(userId)
                || !staffUserRepository.findByUserIdAndStatusAndActiveTrue(userId, StaffUserStatus.ACCEPTED)
                        .isEmpty());
    }

    private List<int[]> nearestPlayers(Long userId, UUID mapDifficultyId, UUID categoryId) {
        return skillRepository.findByUserIdAndCategoryId(userId, categoryId)
                .map(skill -> playRepository.findPbCutsOfNearestPlayers(mapDifficultyId, categoryId, userId,
                        skill.getSkillLevel(), SKILL_REACH, ScoreService.PLAY_MATCH_WINDOW.toSeconds(),
                        NEAREST_PLAYERS))
                .orElseGet(List::of).stream()
                .map(PlayNotes::points)
                .toList();
    }
}
