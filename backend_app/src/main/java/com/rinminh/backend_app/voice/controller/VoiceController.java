package com.rinminh.backend_app.voice.controller;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.security.AuthenticatedUser;
import com.rinminh.backend_app.common.util.RequestValues;
import com.rinminh.backend_app.voice.dto.response.VoiceDraft;
import com.rinminh.backend_app.voice.service.VoiceService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.*;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/voice")
public class VoiceController {
    private final VoiceService voice;
    public VoiceController(VoiceService voice) { this.voice = voice; }

    @PostMapping(value = "/parse", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public VoiceDraft parse(@AuthenticationPrincipal AuthenticatedUser user, @RequestPart("audio") MultipartFile audio,
            HttpServletRequest request) throws IOException, jakarta.servlet.ServletException {
        if (request.getQueryString() != null) throw ApiException.invalidRequest();
        var parts = request.getParts();
        if (parts.stream().anyMatch(p -> !Set.of("audio", "walletId").contains(p.getName()))
                || parts.stream().filter(p -> p.getName().equals("audio")).count() != 1
                || parts.stream().filter(p -> p.getName().equals("walletId")).count() > 1) throw ApiException.invalidRequest();
        if (parts.stream().anyMatch(p -> p.getName().equals("walletId") && p.getSubmittedFileName() != null)) throw ApiException.invalidRequest();
        String hint = request.getParameter("walletId");
        return voice.parse(user.userId(), audio, hint == null ? null : RequestValues.id(hint));
    }
}
