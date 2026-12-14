package com.rinminh.backend_app.voice.service;

import com.rinminh.backend_app.common.exception.ApiException;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/** Strict supported subset: RIFF/WAVE, uncompressed PCM16 mono 16kHz, at most 30 seconds. */
@Component
public class WaveAudioValidator {
    public static final int MAX_BYTES = 10 * 1024 * 1024;

    public byte[] validate(MultipartFile file) {
        if (file == null || file.isEmpty()) throw ApiException.invalidRequest();
        if (file.getSize() > MAX_BYTES) throw tooLarge();
        String mime = file.getContentType();
        if (mime == null || !Set.of("audio/wav", "audio/x-wav", "audio/wave").contains(mime.toLowerCase(Locale.ROOT))) throw unsupported();
        byte[] bytes;
        try (var stream = file.getInputStream()) { bytes = stream.readNBytes(MAX_BYTES + 1); }
        catch (IOException ex) { throw ApiException.invalidRequest(); }
        if (bytes.length > MAX_BYTES) throw tooLarge();
        validateBytes(bytes);
        return bytes;
    }

    public void validateBytes(byte[] bytes) {
        if (bytes == null || bytes.length < 44) throw unsupported();
        var b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (!tag(bytes, 0).equals("RIFF") || !tag(bytes, 8).equals("WAVE") || uint(b, 4) != bytes.length - 8L) throw unsupported();
        boolean format = false, data = false;
        long dataBytes = 0;
        int position = 12;
        while (position < bytes.length) {
            if (bytes.length - position < 8) throw unsupported();
            String chunk = tag(bytes, position);
            long length = uint(b, position + 4), start = position + 8L, end = start + length;
            if (end > bytes.length) throw unsupported();
            if (chunk.equals("fmt ")) {
                if (format || data || (length != 16 && length != 18)) throw unsupported();
                int at = (int) start;
                if (ushort(b, at) != 1 || ushort(b, at + 2) != 1 || uint(b, at + 4) != 16000
                        || uint(b, at + 8) != 32000 || ushort(b, at + 12) != 2 || ushort(b, at + 14) != 16
                        || (length == 18 && ushort(b, at + 16) != 0)) throw unsupported();
                format = true;
            } else if (chunk.equals("data")) {
                if (!format || data || length == 0 || length % 2 != 0) throw unsupported();
                data = true; dataBytes = length;
            }
            long next = end + (length & 1); // RIFF chunks are padded to even-byte boundaries.
            if (next > bytes.length) throw unsupported();
            position = (int) next;
        }
        if (!format || !data) throw unsupported();
        if (dataBytes > 30L * 32000) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Audio duration must not exceed 30 seconds.");
    }
    private static String tag(byte[] b, int at) { return new String(b, at, 4, StandardCharsets.US_ASCII); }
    private static long uint(ByteBuffer b, int at) { return Integer.toUnsignedLong(b.getInt(at)); }
    private static int ushort(ByteBuffer b, int at) { return Short.toUnsignedInt(b.getShort(at)); }
    private static ApiException unsupported() { return new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_AUDIO_FORMAT", "Use WAV PCM 16-bit mono 16 kHz audio."); }
    private static ApiException tooLarge() { return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "AUDIO_TOO_LARGE", "Audio file exceeds 10 MiB."); }
}
