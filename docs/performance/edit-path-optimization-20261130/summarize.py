"""Recompute paired edit-path summaries and verify rendered pixel controls."""
from pathlib import Path
import json
import math
import statistics

root = Path(__file__).resolve().parent
summary = {}
for name in ['thinkpad', 'linux-ci', 'macos-ci', 'windows-ci']:
    report = json.loads((root/f'{name}-models.json').read_text())
    assert report['exit'] == 0 and report['fixture_removed'] and not report['errors']
    assert len(report['runs']) == 6
    operations = {s['operation'] for r in report['runs'] for s in r['result']['samples']}
    summary[name] = dict(os=report['os'], architecture=report['architecture'], operations={})
    for operation in sorted(operations):
        values = [s for r in report['runs'] for s in r['result']['samples'] if s['operation'] == operation]
        if operation.startswith('pixels-'):
            assert len({s['checksum'] for s in values}) == 1
            assert all(s['ink_pixels'] >= 100 for s in values)
            continue
        result = summary[name]['operations'][operation] = {}
        for label in ['baseline', 'candidate']:
            rows = [s for r in report['runs'] if r['editor'] == label
                    for s in r['result']['samples'] if s['operation'] == operation]
            times = sorted(s['ms'] for s in rows)
            result[label] = dict(samples=len(rows), median_ms=statistics.median(times),
                p95_ms=times[math.ceil(len(times)*.95)-1],
                allocated_kib=statistics.median(s['allocated_bytes'] for s in rows)/1024,
                cpu_median_ms=statistics.median(s['cpu_ms'] for s in rows))
(root/'summary.json').write_text(json.dumps(summary, indent=2)+'\n')
print('Four native environments and all baseline/candidate source-pixel controls verified.')
