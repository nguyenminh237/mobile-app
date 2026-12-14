"""Lossless original-text offsets for segmented PhoBERT BPE. No dataset/model fitting."""
import unicodedata

LABELS = ['O', 'B-NOTE', 'I-NOTE']
PTB = {'-LRB-':'(', '-RRB-':')', '-LSB-':'[', '-RSB-':']', '-LCB-':'{', '-RCB-':'}', '``':'"', "''":'"'}


def nfc_mapping(text):
    chars, mapping = [], []
    index = 0
    while index < len(text):
        end = index + 1
        while end < len(text) and unicodedata.combining(text[end]): end += 1
        normalized = unicodedata.normalize('NFC', text[index:end])
        for char in normalized:
            chars.append(char); mapping.append((index,end))
        index = end
    normalized = ''.join(chars)
    if normalized != unicodedata.normalize('NFC', text):
        raise ValueError('Unsupported Unicode composition')
    return normalized, mapping


def canonical(char):
    # RDR may normalize tone placement (hoà -> hòa). Keep base letters/breve/circumflex,
    # allow only tone differences in offset alignment; output always slices original text.
    punctuation = {'“':'"','”':'"','‘':"'",'’':"'",'–':'-','—':'-','…':'…'}
    char = punctuation.get(char,char)
    return unicodedata.normalize('NFC',''.join(c for c in unicodedata.normalize('NFD',char)
        if c not in '\u0300\u0301\u0303\u0309\u0323'))


def encode(text, tokenizer, segmenter, max_length=256):
    normalized, original_map = nfc_mapping(text)
    segmented = ' '.join(segmenter.word_segment(normalized))
    words = [PTB.get(word,word) for word in segmented.split()]
    visible = [(c,span) for c,span in zip(normalized,original_map) if not c.isspace() and c!='_']
    cursor = 0; pieces = []; offsets = []
    for word in words:
        word_map = []
        for char in word:
            if char == '_':
                word_map.append(None);continue
            if cursor >= len(visible) or canonical(char) != canonical(visible[cursor][0]):
                raise ValueError('Segmenter altered non-whitespace lexical characters')
            word_map.append(visible[cursor][1]); cursor += 1
        bpe = tokenizer.tokenize(word)
        reconstructed = ''.join(p[:-2] if p.endswith('@@') else p for p in bpe)
        if reconstructed != word:
            raise ValueError('BPE does not reconstruct segmented word')
        start = 0
        for piece in bpe:
            value = piece[:-2] if piece.endswith('@@') else piece
            end = start + len(value)
            mapped = [span for span in word_map[start:end] if span is not None]
            pieces.append(piece); offsets.append((mapped[0][0],mapped[-1][1]) if mapped else None)
            start = end
    if cursor != len(visible): raise ValueError('Segmenter omitted original characters')
    ids = [tokenizer.bos_token_id, *tokenizer.convert_tokens_to_ids(pieces), tokenizer.eos_token_id]
    if len(ids) > max_length:
        raise ValueError('Input exceeds fixed token limit; no silent truncation')
    return {'input_ids':ids,'attention_mask':[1]*len(ids),'offsets':[None,*offsets,None],
            'pieces':['<s>',*pieces,'</s>'],'segmented': ' '.join(words)}


def bio_labels(encoded, start, end):
    labels = [-100 if span is None else 0 for span in encoded['offsets']]
    if start is None:
        if end is not None: raise ValueError('Incomplete null span')
        return labels
    selected = []
    for index,span in enumerate(encoded['offsets']):
        if span is not None and span[0]<end and span[1]>start:
            if not (start<=span[0]<span[1]<=end):
                raise ValueError('Gold boundary is inside one BPE token')
            selected.append(index)
    if not selected or encoded['offsets'][selected[0]][0]!=start or encoded['offsets'][selected[-1]][1]!=end:
        raise ValueError('Gold span cannot be represented exactly')
    for position,index in enumerate(selected): labels[index] = 1 if position==0 else 2
    return labels


def decode(text, offsets, labels, scores=None):
    """One contiguous span. I after O starts a candidate; never joins disjoint spans."""
    groups = []; current = []
    for index,(span,label) in enumerate(zip(offsets,labels)):
        if span is None or label == 0:
            if current: groups.append(current);current=[]
            continue
        if label not in (1,2): raise ValueError('Unknown BIO label')
        if label==1 and current: groups.append(current);current=[]
        current.append(index)
    if current:groups.append(current)
    if not groups:return None
    if scores is None:
        selected=max(groups,key=lambda group:len(group))
    else:
        selected=max(groups,key=lambda group:sum(float(scores[i][labels[i]])-float(scores[i][0]) for i in group))
    start,end=offsets[selected[0]][0],offsets[selected[-1]][1]
    while start<end and text[start].isspace():start+=1
    while end>start and text[end-1].isspace():end-=1
    if start==end or end-start>255:raise ValueError('Decoded note outside allowed length')
    return {'note':text[start:end],'note_start':start,'note_end':end}


def token_score(expected, predicted):
    true_positive = sum(a>0 and b>0 for a,b in zip(expected,predicted) if a!=-100)
    false_positive = sum(a==0 and b>0 for a,b in zip(expected,predicted) if a!=-100)
    false_negative = sum(a>0 and b==0 for a,b in zip(expected,predicted) if a!=-100)
    return true_positive,false_positive,false_negative
