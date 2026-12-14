import type { WalletResponse } from '../api/contracts';
import type { Request } from '../api/http';
import type { Session } from '../auth/session';
import { ledgerId } from '../transactions/ledger-validation';
import { readVoiceDraft } from './draft';
import type { VoiceFile } from './recording';
import { maxWaveBytes, waveRate } from './wave';

export function voiceAudioPart(size: number, read: () => Promise<Uint8Array>) {
  return {
    name: 'audio.wav',
    type: 'audio/wav',
    size,
    async bytes() {
      const bytes = await read();
      if (bytes.length !== size) throw new Error('Tệp ghi âm đã thay đổi.');
      return bytes;
    },
  };
}

type VoiceAudio = Blob | ReturnType<typeof voiceAudioPart>;

export function voiceParseRequest(file: VoiceFile, hint: WalletResponse | undefined, current: () => boolean, signal: AbortSignal,
  audio: VoiceAudio): Request {
  if (file.bytes < 44 || file.bytes > maxWaveBytes || file.sampleRate !== waveRate || file.channels !== 1 ||
    file.bits !== 16 || file.frames < 1 || file.frames > 480_000 || audio.size !== file.bytes) {
    throw new Error('Tệp ghi âm chưa đạt giới hạn WAV.');
  }
  if (hint && hint.closedAt !== null) throw new Error('Chọn ví còn mở hoặc bỏ gợi ý.');
  const walletId = hint ? ledgerId(hint.id) : undefined;
  return {
    operation: 'parseVoice', method: 'POST', path: '/api/v1/voice/parse', expectedStatus: 200,
    multipart: { signal, current, timeout: 45_000, body: () => {
      const data = new FormData();
      // The file cap leaves 1 MiB for these fixed multipart headers and the optional ASCII ID.
      // Expo's FormData encoder accepts file-like parts with bytes(), in addition to standard Blobs.
      data.append('audio', audio as Blob, 'audio.wav');
      if (walletId !== undefined) data.append('walletId', walletId);
      return data;
    } },
  };
}

export async function parseVoice(session: Session, file: VoiceFile, hint: WalletResponse | undefined,
  current: () => boolean, signal: AbortSignal, audio: VoiceAudio) {
  const value = await session.request<unknown>(voiceParseRequest(file, hint, current, signal, audio));
  return readVoiceDraft(value);
}
