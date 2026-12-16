#!/usr/bin/env python3
"""Text nodes whose drawn boxes overlap each other, and text boxes taller than
the row that holds them.

uiautomator gives every node a bounds rectangle. Two leaves that both carry text
and share area is the signature of two rows drawn on top of each other; a leaf
whose height is less than the text it should hold cannot be seen here, so that
half stays a question for the pixels. Usage: ui_overlap.py <dump.xml>
"""
import re
import sys

BOUNDS = re.compile(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"')
ATTR = re.compile(r'([\w-]+)="([^"]*)"')


def nodes(path):
    text = open(path, encoding='utf-8', errors='ignore').read()
    out = []
    for m in re.finditer(r'<node[^>]*>', text):
        tag = m.group(0)
        b = BOUNDS.search(tag)
        if not b:
            continue
        x1, y1, x2, y2 = (int(v) for v in b.groups())
        if x2 <= x1 or y2 <= y1:
            continue
        attrs = dict(ATTR.findall(tag))
        label = attrs.get('text') or attrs.get('content-desc') or ''
        out.append({
            'label': label,
            'cls': attrs.get('class', '').rsplit('.', 1)[-1],
            'box': (x1, y1, x2, y2),
            'depth': tag.count(' ') // 1,
            'tag': tag,
        })
    return out


def main():
    path = sys.argv[1]
    items = nodes(path)
    labelled = [n for n in items if n['label'].strip()]
    pairs = 0
    for i in range(len(labelled)):
        a = labelled[i]
        for j in range(i + 1, len(labelled)):
            b = labelled[j]
            ax1, ay1, ax2, ay2 = a['box']
            bx1, by1, bx2, by2 = b['box']
            ox = min(ax2, bx2) - max(ax1, bx1)
            oy = min(ay2, by2) - max(ay1, by1)
            if ox > 4 and oy > 4:
                pairs += 1
                print('OVERLAP %dx%d px: %r %s %s  vs  %r %s %s' % (
                    ox, oy, a['label'][:40], a['cls'], a['box'],
                    b['label'][:40], b['cls'], b['box']))
    print('labels: %d, overlaps: %d' % (len(labelled), pairs))
    # The shortest labelled leaf: at 1.3 a row that kept its old height shows up
    # as a text box much shorter than its neighbours.
    leaves = sorted((n for n in labelled if n['cls'] in ('TextView', 'EditText')),
                    key=lambda n: n['box'][3] - n['box'][1])
    for n in leaves[:6]:
        print('short  %3dpx  %r %s' % (n['box'][3] - n['box'][1], n['label'][:40], n['box']))


if __name__ == '__main__':
    main()
