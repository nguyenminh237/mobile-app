import { AudioModule, getRecordingPermissionsAsync, requestRecordingPermissionsAsync } from 'expo-audio';
import { Platform } from 'react-native';
import { Recording } from './recording';
import { VoiceCache } from './voice-cache';
import { waveRate } from './wave';

export function nativeRecording(cache: VoiceCache) {
  return new Recording({
    permission: getRecordingPermissionsAsync,
    request: requestRecordingPermissionsAsync,
    next: () => cache.next(),
    check: uri => cache.check(uri),
    discard: uri => cache.discard(uri),
    async capture(uri, activity, interrupted) {
      if (Platform.OS !== 'android' && Platform.OS !== 'ios') throw new Error('Cần điện thoại để ghi âm.');
      const stream = new AudioModule.AudioStream({ sampleRate: waveRate, channels: 1, encoding: 'int16' });
      const buffer = stream.addListener('audioStreamBuffer', activity);
      const status = stream.addListener('audioStreamStatus', ({ isStreaming }) => { if (!isStreaming) interrupted(); });
      function release() {
        buffer.remove();
        status.remove();
        try { stream.stop(); } finally { stream.release(); }
      }
      try {
        await stream.start();
        if (stream.sampleRate !== waveRate || stream.channels !== 1) throw new Error('Định dạng microphone chưa phù hợp.');
        await stream.startFileRecordingAsync({ uri, format: 'wav' });
      } catch (error) {
        release();
        throw error;
      }
      return {
        async close(keep) {
          try { if (keep) await stream.stopFileRecordingAsync(); }
          finally { release(); }
        },
      };
    },
  });
}
