package com.rinminh.backend_app.voice;

import java.nio.*;
import java.nio.charset.StandardCharsets;

public final class WaveFixtures {
    private WaveFixtures() { }
    public static byte[] wave(int frames) {
        int size = frames * 2;
        var b = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + size).put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII));
        b.putInt(16).putShort((short) 1).putShort((short) 1).putInt(16000).putInt(32000).putShort((short) 2).putShort((short) 16);
        b.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(size);
        return b.array(); // Silence fixture; no real user recording.
    }
}
