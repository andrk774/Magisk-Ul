"""Check Android string keys and formatting. Default mode allows translation fallback."""
import argparse
import re
from pathlib import Path
from collections import Counter
import xml.etree.ElementTree as ET

RES = Path(__file__).resolve().parents[1] / 'app/core/src/main/res'
RESOURCE_ROOTS = (RES, RES.parents[3] / 'apk/src/main/res')
TOKEN = re.compile(r"%(?:(\d+)\$)?([-#+ 0,(<]*)(?:\d+)?(?:\.\d+)?([tT][a-zA-Z]|[bBhHsScCdoxXeEfgGaA%n])")

def signature(text):
    args = Counter()
    implicit = last = 0
    for match in TOKEN.finditer(text):
        index, flags, kind = match.groups()
        if kind in ('%', 'n'):
            continue
        if index:
            last = int(index)
        elif '<' not in flags:
            implicit += 1
            last = implicit
        # Java Formatter: %tM is minutes, %tm is month. Only t/T changes casing.
        args[last, kind[0].lower() + kind[1:]] += 1
    return args

def read(path):
    if path.is_dir():
        result = {}
        for xml in sorted(path.glob('*.xml')):
            values = read(xml)
            duplicate = result.keys() & values.keys()
            if duplicate:
                raise ValueError(f'{path}: duplicate strings across files: {sorted(duplicate)}')
            result.update(values)
        return result
    result = {}
    for node in ET.parse(path).findall('string'):
        key = node.attrib['name']
        if key in result:
            raise ValueError(f'{path}: duplicate {key}')
        if node.get('translatable') != 'false':
            result[key] = ''.join(node.itertext())
    return result

def check(source, target):
    missing = sorted(source.keys() - target.keys())
    bad = sorted(k for k in source.keys() & target.keys()
                 if not target[k].strip() or signature(source[k]) != signature(target[k]))
    return missing, bad

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--locale', action='append')
    parser.add_argument('--strict', action='store_true', help='fail on missing translations')
    parser.add_argument('--details', action='store_true')
    args = parser.parse_args()
    failed = False
    for res in RESOURCE_ROOTS:
        source = read(res / 'values')
        targets = sorted(p for p in res.glob('values-*') if p.is_dir() and read(p))
        if args.locale:
            targets = [res / ('values-' + lang) for lang in args.locale]
        for path in targets:
            missing, bad = check(source, read(path) if path.exists() else {})
            print(f'{res.parents[2].name}/{path.name}: {len(source)-len(missing)}/{len(source)}, invalid={len(bad)}')
            if args.details and missing:
                print('  missing', *missing)
            if bad:
                print('  invalid', *bad)
            failed |= bool(bad or (missing and args.strict))
    return int(failed)

if __name__ == '__main__':
    raise SystemExit(main())
