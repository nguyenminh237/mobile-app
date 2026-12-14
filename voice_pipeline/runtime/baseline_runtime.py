"""Local, inference-only baseline. stdin/stdout JSON; no network, corpus or finance writes."""
import argparse
import hashlib
import importlib.metadata
import io
import json
from pathlib import Path
import sys

LOCK = Path(__file__).with_name('baseline-v1.0.0.lock.json')
TASKS = ('intent', 'category', 'unsupported', 'category_known')
INTENTS = {'INCOME', 'EXPENSE', 'TRANSFER', 'UNKNOWN'}
CATEGORIES = {'FOOD', 'TRANSPORT', 'SHOPPING', 'BILLS', 'HEALTH', 'EDUCATION',
              'OTHER_EXPENSE', 'SALARY', 'BONUS', 'REFUND', 'OTHER_INCOME'}


def load_bundle(directory):
    lock = json.loads(LOCK.read_text(encoding='utf-8'))
    for name, version in lock['dependencies'].items():
        if importlib.metadata.version(name) != version:
            raise ValueError('Runtime dependency mismatch')
    import joblib
    import warnings
    from sklearn.exceptions import InconsistentVersionWarning
    verified = {}
    for name, digest in lock['files_sha256'].items():
        content = (directory / name).read_bytes()
        if hashlib.sha256(content).hexdigest() != digest:
            raise ValueError('Model integrity mismatch')
        verified[name] = content
    # Only deserialize the bytes verified against the release lock in source control.
    with warnings.catch_warnings():
        warnings.simplefilter('error', InconsistentVersionWarning)
        models = {task: joblib.load(io.BytesIO(verified[task + '.joblib'])) for task in TASKS}
    policy = json.loads(verified['policy.json'])
    if policy != {'intent_threshold': 0.0, 'known_threshold': 0.25, 'category_gap': 0.0}:
        raise ValueError('Unexpected frozen inference policy')
    if set(models['intent'].classes_) != INTENTS or set(models['category'].classes_) != CATEGORIES:
        raise ValueError('Unexpected model label map')
    for task in ('unsupported', 'category_known'):
        if list(models[task].classes_) != ['false', 'true']:
            raise ValueError('Unexpected binary label order')
    return models, policy, lock['version']


def extract(text, models, policy):
    if not isinstance(text, str) or len(text) > 4000:
        raise ValueError('Invalid transcript')
    result = {'actionType': 'UNKNOWN', 'unsupported': False, 'transaction': None, 'transfer': None}
    if not text.strip():
        return result
    action = str(models['intent'].predict([text])[0])
    if action not in INTENTS:
        raise ValueError('Invalid intent')
    result['actionType'] = action
    if action == 'UNKNOWN':
        result['unsupported'] = str(models['unsupported'].predict([text])[0]) == 'true'
    elif action == 'TRANSFER':
        result['transfer'] = {key: None for key in ('sourceWalletId', 'destinationWalletId', 'amount', 'occurredOn', 'note')}
    else:
        import numpy as np
        scores = np.asarray(models['category'].decision_function([text]))[0]
        order = np.argsort(scores)
        gap = float(scores[order[-1]] - scores[order[-2]])
        known = float(models['category_known'].decision_function([text])[0])
        category = str(models['category'].classes_[order[-1]]) if known >= policy['known_threshold'] and gap >= policy['category_gap'] else None
        result['transaction'] = {'walletId': None, 'amount': None, 'categoryCode': category, 'occurredOn': None, 'note': None}
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--bundle', required=True, type=Path)
    parser.add_argument('--check', action='store_true')
    args = parser.parse_args()
    try:
        models, policy, version = load_bundle(args.bundle)
        if args.check:
            extract('nhận lương tám triệu', models, policy)
            output = {'ready': True, 'version': version}
        else:
            raw = sys.stdin.buffer.read(32769)
            if len(raw) > 32768:
                raise ValueError('Request too large')
            request = json.loads(raw.decode('utf-8'))
            if not isinstance(request, dict) or set(request) != {'transcript'}:
                raise ValueError('Invalid request')
            output = extract(request['transcript'], models, policy)
        sys.stdout.write(json.dumps(output, ensure_ascii=False, allow_nan=False))
        return 0
    except Exception:
        # Never expose transcript, credentials, paths, traceback or model internals.
        sys.stderr.write('BASELINE_INFERENCE_FAILED\n')
        return 1


if __name__ == '__main__':
    raise SystemExit(main())
