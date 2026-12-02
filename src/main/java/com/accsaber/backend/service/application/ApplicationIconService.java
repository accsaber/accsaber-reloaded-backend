package com.accsaber.backend.service.application;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.accsaber.backend.config.CdnProperties;
import com.accsaber.backend.model.dto.response.application.ApplicationResponse;
import com.accsaber.backend.repository.application.ApplicationRepository;
import com.accsaber.backend.service.media.MediaFormat;
import com.accsaber.backend.service.media.MediaProcessingService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ApplicationIconService {

    private static final String SUBDIR = "application-icons";

    private final ApplicationRepository applicationRepository;
    private final ApplicationService applicationService;
    private final MediaProcessingService mediaProcessingService;
    private final CdnProperties cdn;

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ApplicationResponse upload(Long ownerId, UUID id, MultipartFile file) {
        applicationRepository.requireOwned(id, ownerId);
        String url = mediaProcessingService.storeImage(file, SUBDIR, id.toString(), MediaFormat.WEBP,
                cdn.getAvatarMaxDimension());
        return applicationService.setIcon(ownerId, id, url);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ApplicationResponse remove(Long ownerId, UUID id) {
        ApplicationResponse application = applicationService.setIcon(ownerId, id, null);
        mediaProcessingService.deleteIfExists(SUBDIR, id.toString());
        return application;
    }
}
