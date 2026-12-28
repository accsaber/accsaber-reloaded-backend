package com.accsaber.backend.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.accsaber.backend.controller.user.PlayController;
import com.accsaber.backend.model.dto.request.score.PlayFilter;
import com.accsaber.backend.model.entity.score.PlayEndType;
import com.accsaber.backend.service.coach.CoachService;
import com.accsaber.backend.service.score.PlayQueryService;

class PlayWireTest {

    @Test
    void everyPlayFilterIsOptional() throws Exception {
        PlayQueryService service = mock(PlayQueryService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new PlayController(service, mock(CoachService.class))).setCustomArgumentResolvers(
                new AuthenticationPrincipalArgumentResolver(), new PageableHandlerMethodArgumentResolver()).build();

        mvc.perform(get("/v1/users/1/plays"));
        mvc.perform(get("/v1/users/1/plays?endType=quit,failed&fullCombo=true&minAccuracy=0.9"));

        verify(service).findByUser(eq(1L), any(), eq(new PlayFilter(null, false, null, null)), any(), any());
        verify(service).findByUser(eq(1L), any(),
                eq(new PlayFilter(Set.of(PlayEndType.quit, PlayEndType.failed), true, 0.9, null)), any(), any());
    }
}
