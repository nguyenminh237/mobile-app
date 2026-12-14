package com.rinminh.backend_app.voice;

import com.rinminh.backend_app.voice.service.WaveAudioValidator;
import com.rinminh.backend_app.common.exception.ApiException;
import java.nio.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import static org.assertj.core.api.Assertions.*;

class WaveAudioValidatorTest {
    private final WaveAudioValidator validator = new WaveAudioValidator();
    @Test void acceptsExactThirtySecondsAndAllDeclaredMimeAliases() {
        var bytes = WaveFixtures.wave(480000);
        for (String mime : List.of("audio/wav", "audio/x-wav", "audio/wave", "AUDIO/WAV"))
            assertThat(validator.validate(new MockMultipartFile("audio", "ignored.bin", mime, bytes))).isEqualTo(bytes);
    }
    @Test void rejectsOneFrameOverDuration() {
        assertThatThrownBy(() -> validator.validateBytes(WaveFixtures.wave(480001))).isInstanceOfSatisfying(ApiException.class,
                ex -> { assertThat(ex.status().value()).isEqualTo(400); assertThat(ex.code()).isEqualTo("INVALID_REQUEST"); });
    }
    @Test void rejectsSpoofedFormatMetadataAndWrongPcmVariants() {
        int[][] mutations = {{20,3},{22,2},{24,44100},{28,123},{32,4},{34,8}};
        for (var change : mutations) {
            var bytes = WaveFixtures.wave(100); var b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            if(change[0]==24 || change[0]==28) b.putInt(change[0],change[1]); else b.putShort(change[0],(short)change[1]);
            unsupported(bytes);
        }
    }
    @Test void rejectsBrokenRiffLengthsTruncationAndMissingChunks() {
        var valid = WaveFixtures.wave(100);
        for (int size : List.of(0,12,43,valid.length-1)) unsupported(Arrays.copyOf(valid,size));
        for (int offset : List.of(0,8,12,36)) { var bytes=valid.clone(); bytes[offset]='X'; unsupported(bytes); }
        var huge=valid.clone(); ByteBuffer.wrap(huge).order(ByteOrder.LITTLE_ENDIAN).putInt(40,-1); unsupported(huge);
        var odd=valid.clone(); ByteBuffer.wrap(odd).order(ByteOrder.LITTLE_ENDIAN).putInt(40,199); unsupported(odd);
    }
    @Test void supportsPaddedAncillaryChunksButRejectsDuplicateData() {
        var valid=WaveFixtures.wave(100); var result=new byte[valid.length+10];
        System.arraycopy(valid,0,result,0,36);
        var b=ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN); b.putInt(4,result.length-8);
        b.position(36); b.put(new byte[]{'J','U','N','K'}).putInt(1).put((byte)0).put((byte)0);
        System.arraycopy(valid,36,result,46,valid.length-36); validator.validateBytes(result);
        var duplicate=Arrays.copyOf(valid,valid.length+10); var d=ByteBuffer.wrap(duplicate).order(ByteOrder.LITTLE_ENDIAN);
        d.putInt(4,duplicate.length-8); d.position(valid.length); d.put(new byte[]{'d','a','t','a'}).putInt(2).putShort((short)0); unsupported(duplicate);
    }
    @Test void fileLimitEmptyAndMimeGateAreEnforcedBeforeParsing() {
        assertThatThrownBy(() -> validator.validate(new MockMultipartFile("audio",new byte[0]))).isInstanceOfSatisfying(ApiException.class,ex->assertThat(ex.status().value()).isEqualTo(400));
        for (String mime : List.of("audio/mpeg","audio/mp4","application/octet-stream")) assertThatThrownBy(() -> validator.validate(new MockMultipartFile("audio","fake.wav",mime,WaveFixtures.wave(100))))
                .isInstanceOfSatisfying(ApiException.class,ex->assertThat(ex.status().value()).isEqualTo(415));
        assertThatThrownBy(() -> validator.validate(new MockMultipartFile("audio","big.wav","audio/wav",new byte[WaveAudioValidator.MAX_BYTES+1])))
                .isInstanceOfSatisfying(ApiException.class,ex->assertThat(ex.status().value()).isEqualTo(413));
    }
    private void unsupported(byte[] bytes) { assertThatThrownBy(() -> validator.validateBytes(bytes)).isInstanceOfSatisfying(ApiException.class,
            ex -> { assertThat(ex.status().value()).isEqualTo(415); assertThat(ex.code()).isEqualTo("UNSUPPORTED_AUDIO_FORMAT"); }); }
}
