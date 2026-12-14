package com.rinminh.backend_app.voice.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Pattern;
import org.hibernate.validator.constraints.CodePointLength;

public record DraftTransfer(
        @JsonProperty(required = true) @Pattern(regexp = "[1-9][0-9]{0,18}") String sourceWalletId,
        @JsonProperty(required = true) @Pattern(regexp = "[1-9][0-9]{0,18}") String destinationWalletId,
        @JsonProperty(required = true) @Pattern(regexp = "[1-9][0-9]{0,14}") String amount,
        @JsonProperty(required = true) @Pattern(regexp = "[0-9]{4}-[0-9]{2}-[0-9]{2}") String occurredOn,
        @JsonProperty(required = true) @CodePointLength(max = 255) String note) { }
