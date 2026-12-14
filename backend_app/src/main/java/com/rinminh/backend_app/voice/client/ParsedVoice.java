package com.rinminh.backend_app.voice.client;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.rinminh.backend_app.voice.dto.response.*;
import com.rinminh.backend_app.voice.enums.DraftActionType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.CodePointLength;

/** Internal adapter output, distinct from the public draft; server derives id/status/missing fields. */
public record ParsedVoice(
        @JsonProperty(required = true) @NotNull DraftActionType actionType,
        @JsonProperty(required = true) @NotNull @CodePointLength(max = 4000) String transcript,
        @JsonProperty(required = true) @Valid DraftTransaction transaction,
        @JsonProperty(required = true) @Valid DraftTransfer transfer,
        @JsonProperty(required = true) @NotNull Boolean unsupported) {
    @Override public String toString() { return "ParsedVoice[content redacted]"; }
}
