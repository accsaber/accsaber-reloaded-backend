package com.accsaber.backend.model.event;

import com.accsaber.backend.model.entity.score.Play;

public record PlaySubmittedEvent(Play play, boolean pb) {
}
