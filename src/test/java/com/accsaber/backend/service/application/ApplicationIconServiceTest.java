package com.accsaber.backend.service.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.web.multipart.MultipartFile;

import com.accsaber.backend.config.CdnProperties;
import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.repository.application.ApplicationRepository;
import com.accsaber.backend.service.media.MediaProcessingService;

class ApplicationIconServiceTest {

    @Test
    void anotherPlayersApplicationIsRefusedBeforeAnythingIsStored() {
        UUID id = UUID.randomUUID();
        ApplicationRepository applications = mock(ApplicationRepository.class);
        MediaProcessingService media = mock(MediaProcessingService.class);
        when(applications.requireOwned(id, 7L)).thenThrow(new ResourceNotFoundException("Application", id));
        ApplicationIconService service = new ApplicationIconService(applications, mock(ApplicationService.class),
                media, new CdnProperties());

        assertThatThrownBy(() -> service.upload(7L, id, mock(MultipartFile.class)))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(media);
    }
}
