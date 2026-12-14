export const maxWaveBytes = 10 * 1024 * 1024;
export const waveRate = 16_000;
const maxDataBytes = 30 * waveRate * 2;

function waveChunks(bytes: Uint8Array) {
  const invalid = () => new Error('Cần tệp WAV PCM 16-bit mono 16 kHz có dữ liệu ghi âm.');
  if (bytes.length > maxWaveBytes) throw new Error('Tệp ghi âm vượt 10 MiB.');
  if (bytes.length < 44) throw invalid();
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const size = (offset: number) => view.getUint32(offset, true);
  const short = (offset: number) => view.getUint16(offset, true);
  const tag = (offset: number) => String.fromCharCode(...bytes.subarray(offset, offset + 4));
  if (tag(0) !== 'RIFF' || tag(8) !== 'WAVE' || size(4) !== bytes.length - 8) throw invalid();
  let format = false, data: { offset: number; length: number } | undefined;
  for (let at = 12; at < bytes.length;) {
    if (at + 8 > bytes.length) throw invalid();
    const length = size(at + 4), offset = at + 8;
    const next = offset + length + (length % 2);
    if (next > bytes.length) throw invalid();
    if (tag(at) === 'fmt ') {
      if (format || (length !== 16 && length !== 18) || short(offset) !== 1 || short(offset + 2) !== 1 ||
        size(offset + 4) !== waveRate || size(offset + 8) !== waveRate * 2 || short(offset + 12) !== 2 ||
        short(offset + 14) !== 16 || (length === 18 && short(offset + 16) !== 0)) throw invalid();
      format = true;
    } else if (tag(at) === 'data') {
      if (!format || data || !length || length % 2 !== 0) throw invalid();
      data = { offset, length };
    }
    at = next;
  }
  if (!data) throw invalid();
  return data;
}

export function inspectWave(bytes: Uint8Array) {
  const data = waveChunks(bytes);
  if (data.length > maxDataBytes) throw new Error('Đoạn ghi âm dài hơn 30 giây.');
  const frames = data.length / 2;
  return { bytes: bytes.length, frames, seconds: frames / waveRate, sampleRate: waveRate, channels: 1, bits: 16 } as const;
}

export function fitWave(bytes: Uint8Array) {
  const { offset, length } = waveChunks(bytes);
  if (length <= maxDataBytes) return bytes;
  const result = new Uint8Array(bytes.length - (length - maxDataBytes));
  result.set(bytes.subarray(0, offset + maxDataBytes));
  result.set(bytes.subarray(offset + length), offset + maxDataBytes);
  const view = new DataView(result.buffer);
  view.setUint32(4, result.length - 8, true);
  view.setUint32(offset - 4, maxDataBytes, true);
  return result;
}
