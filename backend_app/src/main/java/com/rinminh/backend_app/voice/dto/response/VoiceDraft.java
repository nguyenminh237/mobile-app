package com.rinminh.backend_app.voice.dto.response;

import com.rinminh.backend_app.voice.enums.*;
import java.util.List;

/** Response only. A complete draft still requires user confirmation through the financial APIs. */
public record VoiceDraft(String draftId, DraftStatus status, DraftActionType actionType, String transcript,
        DraftTransaction transaction, DraftTransfer transfer, List<String> missingFields, List<String> warnings) {
    @Override public String toString() { return "VoiceDraft[content redacted]"; }
}
