package com.accsaber.backend.service.mission;

import java.util.Random;

import com.accsaber.backend.model.dto.EventMissionTargets;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.user.UserCategorySkill;

record MissionRequest(MissionDraw draw, MissionTemplate template, Category category, MissionBand band,
        double skillLevel) {

    Long userId() {
        return draw.ctx().userId();
    }

    Random rng() {
        return draw.rng();
    }

    EventMissionTargets settings() {
        return template.getEventTargets();
    }

    UserCategorySkill skill() {
        return draw.ctx().skillByCategoryId().get(category.getId());
    }

    boolean canTargetAp() {
        return skill() != null && skill().getRawApForOneGain() != null && category.getScoreCurve() != null;
    }

    MissionRequest on(MissionBand other) {
        return new MissionRequest(draw, template, category, other, skillLevel);
    }

    int minCount() {
        return template.getTargetCountMin() != null ? template.getTargetCountMin() : 1;
    }

    int maxCount() {
        return template.getTargetCountMax() != null ? template.getTargetCountMax() : Integer.MAX_VALUE;
    }
}
