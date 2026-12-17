package com.accsaber.backend.service.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.accsaber.backend.model.dto.request.curve.UpdateCurveRequest;
import com.accsaber.backend.model.entity.Curve;
import com.accsaber.backend.model.entity.CurveType;
import com.accsaber.backend.repository.CurveRepository;
import com.accsaber.backend.service.milestone.LevelService;

@ExtendWith(MockitoExtension.class)
class CurveServiceCreateUpdateTest {

    @Mock
    private CurveRepository curveRepository;

    @Mock
    private LevelService levelService;

    @InjectMocks
    private CurveService curveService;

    @Nested
    class UpdateCurve {

        @Test
        void partialUpdate_onlyChangesProvidedFields() {
            Curve existing = Curve.builder()
                    .id(UUID.randomUUID())
                    .name("Original")
                    .type(CurveType.FORMULA)
                    .formula("EXPONENTIAL_DECAY")
                    .xParameterName("position")
                    .xParameterValue(1.0)
                    .yParameterName("base")
                    .yParameterValue(0.965)
                    .build();

            UpdateCurveRequest request = new UpdateCurveRequest();
            request.setName("Updated Name");

            when(curveRepository.findByIdAndActiveTrue(existing.getId())).thenReturn(Optional.of(existing));
            when(curveRepository.save(any())).thenReturn(existing);

            curveService.updateCurve(existing.getId(), request);

            assertThat(existing.getName()).isEqualTo("Updated Name");
            assertThat(existing.getFormula()).isEqualTo("EXPONENTIAL_DECAY");
            assertThat(existing.getYParameterValue()).isEqualByComparingTo(0.965);
            verify(levelService).evictLevelCurveCache();
        }
    }
}
