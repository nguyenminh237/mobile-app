"""Research-only single-span BIO decoding with original Unicode word boundaries.

Choose the highest positive logit advantage over all-O among contiguous legal spans.
No gold, classification labels or dataset-specific strings are inputs. Never expands raw output.
"""
import math
import unicodedata


def is_word(char):
    return char == '_' or unicodedata.category(char)[0] in 'LMN'


def decode_words(text, offsets, scores):
    if len(offsets) != len(scores):
        raise ValueError('Offsets/logits mismatch')
    if any(len(row) != 3 or not all(math.isfinite(float(x)) for x in row) for row in scores):
        raise ValueError('Expected finite O/B/I logits')
    best, selected = 0.0, None
    for first, begin in enumerate(offsets):
        if begin is None:
            continue
        start = begin[0]
        if start and is_word(text[start-1]) and is_word(text[start]):
            continue
        advantage = 0.0
        for last in range(first, len(offsets)):
            span = offsets[last]
            if span is None:
                break
            end = span[1]
            if end-start > 255:
                break
            row = scores[last]
            advantage += float(row[1 if first == last else 2])-float(row[0])
            if end < len(text) and is_word(text[end-1]) and is_word(text[end]):
                continue
            if text[start:end] != text[start:end].strip():
                continue
            if advantage > best:
                best, selected = advantage, (start, end)
    if selected is None:
        return None
    start, end = selected
    return {'note': text[start:end], 'note_start': start, 'note_end': end}
