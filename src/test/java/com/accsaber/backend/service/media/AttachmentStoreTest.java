package com.accsaber.backend.service.media;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.endsWith;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;

class AttachmentStoreTest {

    private final MediaProcessingService media = mock(MediaProcessingService.class);
    private final AttachmentStore store = new AttachmentStore(media);

    @Test
    void anImageIsReencodedAndAPageNeverKeepsAnExtensionTheCdnWouldServe() {
        store.mirror("https://cdn.discordapp.com/attachments/1/2/shot.PNG?ex=1");
        store.mirror("https://cdn.discordapp.com/attachments/1/2/my%20map.zip");
        store.mirror("https://cdn.discordapp.com/attachments/1/2/evil.html");

        verify(media).storeFromUrl(endsWith("shot.PNG?ex=1"), eq("chat"), any(), eq(MediaFormat.WEBP), anyInt());
        verify(media).storeRawFromUrl(endsWith("map.zip"), startsWith("chat/"), eq("my_map.zip"));
        verify(media).storeRawFromUrl(endsWith("evil.html"), startsWith("chat/"), eq("evil.html.bin"));
    }
}
