package com.rinminh.backend_app.voice.client;

import java.time.LocalDate;
import java.util.List;

/** Minimal snapshot: no principal, credentials, balance, session or database entities. */
public record VoiceParserRequest(byte[] audio, String mimeType, LocalDate referenceDate, String timezone,
        String walletHint, List<WalletOption> wallets, List<CategoryOption> categories) {
    public record WalletOption(String id, String name) { }
    public record CategoryOption(String code, String type, String label) { }
    @Override public String toString() { return "VoiceParserRequest[content redacted]"; }
}
