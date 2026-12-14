package com.rinminh.backend_app.voice.service;

import java.text.Normalizer;
import java.util.Locale;

final class TextNormalization {
    private TextNormalization() { }
    /** Preserve Vietnamese distinctions for words whose unaccented forms collide. */
    static String literal(String value) {
        return Normalizer.normalize(value,Normalizer.Form.NFC).toLowerCase(Locale.ROOT)
                .replaceAll("\\s+"," ").strip();
    }
    static String fold(String value) {
        return Normalizer.normalize(value.toLowerCase(Locale.ROOT).replace('đ','d'),Normalizer.Form.NFD)
                .replaceAll("\\p{M}+","").replaceAll("\\s+"," ").strip();
    }
}
