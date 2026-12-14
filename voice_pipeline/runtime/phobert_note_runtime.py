"""Persistent local note inference used by the optional baseline note adapter."""

import argparse
from contextlib import nullcontext
import hashlib
import json
import os
from pathlib import Path
import sys


VERSION = 'phobert-note-pre-accent-v1'
MAX_FRAME = 32768
TOOLS = Path(__file__).resolve().parents[1] / 'tools'


def verify_files(directory, hashes, source_text=False):
    for name, expected in hashes.items():
        if source_text:
            contents = (directory / name).read_bytes().replace(b'\r\n', b'\n')
            if hashlib.sha256(contents).hexdigest() != expected:
                raise ValueError('Note source integrity mismatch')
            continue
        digest = hashlib.sha256()
        with (directory / name).open('rb') as source:
            for chunk in iter(lambda: source.read(1024 * 1024), b''):
                digest.update(chunk)
        if digest.hexdigest() != expected:
            raise ValueError('Note artifact integrity mismatch')


def load(args):
    lock = json.loads(Path(__file__).with_name('phobert-note.lock.json').read_text(encoding='utf-8'))
    if lock['version'] != VERSION:
        raise ValueError('Note runtime version mismatch')
    verify_files(args.model, lock['model'])
    verify_files(args.segmenter, lock['segmenter'])
    verify_files(TOOLS, lock['tools'], source_text=True)
    os.environ['HF_HUB_OFFLINE'] = '1'
    os.environ['TRANSFORMERS_OFFLINE'] = '1'
    sys.path.insert(0, str(TOOLS))
    from predict_phobert_note import load as load_model
    import torch

    torch.set_num_threads(2)
    model, tokenizer, segmenter, config = load_model(args.model, args.segmenter, args.device)
    return model, tokenizer, segmenter, config['max_length']


def predict(text, components, device):
    import numpy as np
    import torch
    from note_word_decoder import decode_words
    from phobert_note_alignment import encode

    if not isinstance(text, str) or len(text) > 4000:
        raise ValueError('Invalid transcript')
    if not text.strip():
        return None
    model, tokenizer, segmenter, max_length = components
    encoded = encode(text, tokenizer, segmenter, max_length)
    inputs = {key: torch.tensor([encoded[key]], device=device) for key in ('input_ids', 'attention_mask')}
    autocast = torch.autocast('cuda', dtype=torch.float16) if device == 'cuda' else nullcontext()
    with torch.inference_mode(), autocast:
        logits = model(**inputs).logits[0].float().cpu().numpy()
    offsets = encoded['offsets']
    span = decode_words(text, offsets, logits)
    if span is None:
        return None
    indexes = [i for i, offset in enumerate(offsets)
               if offset and offset[0] < span['note_end'] and offset[1] > span['note_start']]
    scores = logits[indexes].astype(np.float64)
    probabilities = np.exp(scores - scores.max(axis=1, keepdims=True))
    probabilities /= probabilities.sum(axis=1, keepdims=True)
    return span['note'] if probabilities[:, 1:].sum(axis=1).mean() >= 0.8 else None


def serve(args, wire):
    def send(message):
        wire.write(json.dumps(message, ensure_ascii=False, allow_nan=False) + '\n')
        wire.flush()

    components = load(args)
    predict('Ăn sáng 35 nghìn bằng BIDV', components, args.device)
    send({'ready': True, 'version': VERSION})
    while raw := sys.stdin.buffer.readline(MAX_FRAME + 1):
        if len(raw) > MAX_FRAME or not raw.endswith(b'\n'):
            return 1
        try:
            request = json.loads(raw)
            if not isinstance(request, dict) or request.keys() != {'transcript'}:
                raise ValueError('Invalid request')
            note = predict(request['transcript'], components, args.device)
        except Exception:
            # A note failure leaves the existing transaction/transfer draft usable.
            note = None
        send({'note': note})
    return 0


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--model', required=True, type=Path)
    parser.add_argument('--segmenter', required=True, type=Path)
    parser.add_argument('--device', choices=('cpu', 'cuda'), default='cpu')
    args = parser.parse_args()
    # Keep native JVM/ML diagnostics out of the JSON-lines protocol.
    with os.fdopen(os.dup(sys.stdout.fileno()), 'w', encoding='utf-8', newline='\n') as wire:
        os.dup2(sys.stderr.fileno(), sys.stdout.fileno())
        try:
            return serve(args, wire)
        except Exception:
            sys.stderr.write('PHOBERT_NOTE_RUNTIME_FAILED\n')
            return 1


if __name__ == '__main__':
    raise SystemExit(main())
