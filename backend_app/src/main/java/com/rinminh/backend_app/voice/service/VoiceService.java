package com.rinminh.backend_app.voice.service;

import com.rinminh.backend_app.voice.client.*;
import com.rinminh.backend_app.voice.dto.response.VoiceDraft;
import java.time.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@Service
public class VoiceService {
    private final WaveAudioValidator audio;
    private final VoiceContextService contexts;
    private final VoiceParserGateway provider;
    private final VoiceDraftPolicy policy;
    private final Clock clock;
    public VoiceService(WaveAudioValidator audio, VoiceContextService contexts, VoiceParserGateway provider, VoiceDraftPolicy policy, Clock clock) {
        this.audio = audio; this.contexts = contexts; this.provider = provider; this.policy = policy; this.clock = clock;
    }
    @Transactional(propagation = Propagation.NEVER)
    public VoiceDraft parse(Long owner, MultipartFile file, Long hint) {
        var referenceDate = LocalDate.now(clock.withZone(ZoneId.of("Asia/Ho_Chi_Minh")));
        byte[] bytes = audio.validate(file);
        var context = contexts.snapshot(owner, hint); // Read transaction ends before the provider call.
        var request = new VoiceParserRequest(bytes, "audio/wav", referenceDate,
                "Asia/Ho_Chi_Minh", hint == null ? null : hint.toString(), context.wallets(), context.categories());
        return policy.draft(provider.parse(request), request);
    }
}
