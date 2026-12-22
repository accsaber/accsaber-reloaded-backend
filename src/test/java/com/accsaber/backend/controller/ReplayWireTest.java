package com.accsaber.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.InputStream;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.accsaber.backend.controller.score.SubmitController;
import com.accsaber.backend.controller.user.ReplayController;
import com.accsaber.backend.model.dto.response.score.ScoreResponse;
import com.accsaber.backend.service.score.PluginSubmitService;
import com.accsaber.backend.service.score.PluginSubmitService.Submission;
import com.accsaber.backend.service.score.ReplayService;

class ReplayWireTest {

    private static final Instant ENDED = Instant.parse("2026-12-17T15:40:02.120123600Z");

    @Test
    void submitNamesThePlayItWantsAReplayFor() {
        PluginSubmitService service = mock(PluginSubmitService.class);
        SubmitController controller = new SubmitController(service);
        when(service.submit(any(), any()))
                .thenReturn(new Submission(Optional.of(ScoreResponse.builder().build()), Optional.of(ENDED)))
                .thenReturn(new Submission(Optional.empty(), Optional.empty()));

        assertThat(controller.submit(null, null).getHeaders().getFirst("X-AccSaber-Replay-For"))
                .isEqualTo("2026-12-17T15:40:02.120123600Z");
        assertThat(controller.submit(null, null)).satisfies(shortPlay -> {
            assertThat(shortPlay.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
            assertThat(shortPlay.getHeaders().headerNames()).isEmpty();
        });
    }

    @Test
    void uploadReachesTheServiceAsItWasSent() throws Exception {
        ReplayService service = mock(ReplayService.class);
        AtomicReference<byte[]> received = new AtomicReference<>();
        doAnswer(call -> {
            received.set(call.getArgument(2, InputStream.class).readAllBytes());
            return null;
        }).when(service).store(any(), eq(ENDED), any());

        MockMvcBuilders.standaloneSetup(new ReplayController(service))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build()
                .perform(put("/v1/users/me/plays/{endedAt}/replay", ENDED)
                        .contentType(MediaType.APPLICATION_OCTET_STREAM).content(new byte[] { 'R', 'A', 'C', 'C', 1, -1 }))
                .andExpect(status().isNoContent());

        assertThat(received.get()).containsExactly('R', 'A', 'C', 'C', 1, -1);
    }
}
