import { Directory, File, Paths } from 'expo-file-system';
import { randomUUID } from 'expo-crypto';
import { Platform } from 'react-native';
import { voiceAudioPart } from './api';
import { fitWave, inspectWave, maxWaveBytes } from './wave';
import type { VoiceFile } from './recording';

export class VoiceCache {
  private directory() { return new Directory(Paths.cache, 'dacn2-voice'); }
  private initialized = false;

  initialize() {
    if (this.initialized || Platform.OS === 'web') return;
    const directory = this.directory();
    if (directory.exists) directory.delete();
    directory.create({ idempotent: true, intermediates: true });
    this.initialized = true;
  }

  next() {
    this.initialize();
    return new File(this.directory(), randomUUID() + '.wav').uri;
  }

  async check(uri: string): Promise<VoiceFile> {
    const file = new File(uri);
    if (!file.exists || file.size > maxWaveBytes) throw new Error('Không đọc được tệp ghi âm trong giới hạn 10 MiB.');
    const bytes = await file.bytes();
    const fitted = fitWave(bytes);
    if (fitted !== bytes) file.write(fitted);
    const format = inspectWave(fitted !== bytes ? await file.bytes() : bytes);
    return { uri, ...format };
  }

  upload(file: VoiceFile) {
    return voiceAudioPart(file.bytes, () => {
      const cached = new File(file.uri);
      if (!cached.exists || cached.size !== file.bytes) throw new Error('Tệp ghi âm đã thay đổi.');
      return cached.bytes();
    });
  }

  discard(uri: string) {
    try {
      const file = new File(uri);
      if (file.exists) file.delete();
    } catch {
      // Startup sweeps this app's voice directory if individual deletion fails.
    }
  }
}
