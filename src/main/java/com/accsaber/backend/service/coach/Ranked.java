package com.accsaber.backend.service.coach;

import com.accsaber.backend.model.dto.response.score.CoachingResponse.Finding;

record Ranked(Finding finding, double weight, boolean habit) {
}
