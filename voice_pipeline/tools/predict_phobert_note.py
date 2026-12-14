"""Local saved-note-model inference: text only, no intent/category/gold or finance writes."""
import argparse
import json
from pathlib import Path
from phobert_note_alignment import LABELS,encode,decode


def load(model_dir,segmenter_dir,device='cpu'):
    import torch
    import py_vncorenlp
    from transformers import AutoModelForTokenClassification,AutoTokenizer
    config=json.loads((Path(model_dir)/'note-inference-config.json').read_text(encoding='utf-8'))['config']
    model=AutoModelForTokenClassification.from_pretrained(model_dir,local_files_only=True)
    if [model.config.id2label[i] for i in range(3)]!=LABELS:raise ValueError('Not a note BIO model')
    tokenizer=AutoTokenizer.from_pretrained(model_dir,use_fast=False,local_files_only=True)
    segmenter=py_vncorenlp.VnCoreNLP(annotators=['wseg'],save_dir=str(Path(segmenter_dir).resolve()))
    if device=='cuda' and not torch.cuda.is_available():raise RuntimeError('CUDA unavailable')
    model.to(device);model.eval()
    return model,tokenizer,segmenter,config


def predict(text,model,tokenizer,segmenter,config,device='cpu'):
    import torch
    from contextlib import nullcontext
    if not isinstance(text,str) or len(text)>4000:raise ValueError('Invalid text')
    if not text.strip():return None
    encoded=encode(text,tokenizer,segmenter,config['max_length'])
    inputs={name:torch.tensor([encoded[name]],device=device) for name in ['input_ids','attention_mask']}
    with torch.no_grad(),(torch.autocast('cuda',dtype=torch.float16) if device=='cuda' else nullcontext()):
        logits=model(**inputs).logits[0].float().cpu().numpy()
    return decode(text,encoded['offsets'],logits.argmax(axis=-1).tolist(),logits)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    for name in ['model-dir','segmenter-dir','input-file','output']:parser.add_argument('--'+name,type=Path,required=True)
    parser.add_argument('--device',choices=['cpu','cuda'],default='cpu')
    args=parser.parse_args()
    if args.output.exists():raise ValueError('Inference output exists; no overwrite')
    model,tokenizer,segmenter,config=load(args.model_dir,args.segmenter_dir,args.device)
    results=[]
    for line in args.input_file.read_text(encoding='utf-8').splitlines():
        if not line.strip():continue
        row=json.loads(line)
        if set(row)!={'id','text'}:raise ValueError('Input must contain only id/text')
        try:results.append({'id':row['id'],'span':predict(row['text'],model,tokenizer,segmenter,config,args.device),'failed':False})
        except ValueError:results.append({'id':row['id'],'span':None,'failed':True})
    with args.output.open('x',encoding='utf-8') as stream:
        for row in results:stream.write(json.dumps(row,ensure_ascii=False)+'\n')
    print(json.dumps({'rows':len(results),'failed':sum(r['failed'] for r in results),'saved_model_inference_only':True}))
