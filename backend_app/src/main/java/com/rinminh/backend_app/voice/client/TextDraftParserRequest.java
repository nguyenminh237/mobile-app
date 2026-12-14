package com.rinminh.backend_app.voice.client;

import java.time.LocalDate;
import java.util.List;
import com.rinminh.backend_app.voice.client.VoiceParserRequest.CategoryOption;
import com.rinminh.backend_app.voice.client.VoiceParserRequest.WalletOption;

/** Text-only snapshot; deliberately contains no audio, principal, balances or credentials. */
public record TextDraftParserRequest(String transcript, LocalDate referenceDate, String timezone,
        String walletHint, List<WalletOption> wallets, List<CategoryOption> categories) {
    public TextDraftParserRequest {
        wallets = List.copyOf(wallets);
        categories = List.copyOf(categories);
    }
    @Override public String toString() { return "TextDraftParserRequest[content redacted]"; }
}
