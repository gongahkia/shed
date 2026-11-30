"""Recompute the measured medians and nearest-rank p95 from retained raw samples."""
from pathlib import Path
import json
import math
import statistics

ROOT = Path(__file__).resolve().parent
result = {}
for name in ['thinkpad', 'linux-ci', 'macos-ci', 'windows-ci']:
    report = json.loads((ROOT / f'{name}-models.json').read_text())
    assert report['exit'] == 0 and report['fixture_removed'] and not report['errors']
    output = dict(os=report['os'], architecture=report['architecture'], operations={})
    for run in report['runs']:
        assert run['result']['checks']['encoding_save_roundtrips']
        assert run['result']['checks']['checkpoint_api'] == (run['editor'] == 'candidate')
    operations = sorted({s['operation'] for run in report['runs'] for s in run['result']['samples']})
    for operation in operations:
        output['operations'][operation] = {}
        for label in ['baseline', 'candidate']:
            rows = [s for run in report['runs'] if run['editor'] == label
                    for s in run['result']['samples'] if s['operation'] == operation]
            times = sorted(s['ms'] for s in rows)
            output['operations'][operation][label] = dict(
                samples=len(rows), median_ms=statistics.median(times), p95_ms=times[math.ceil(len(times)*.95)-1],
                allocated_mib=statistics.median(s['allocated_bytes'] for s in rows)/1048576,
                retained_heap_mib=statistics.median(s['retained_heap_delta'] for s in rows)/1048576
                    if 'retained_heap_delta' in rows[0] else None)
    result[name] = output
(ROOT / 'summary.json').write_text(json.dumps(result, indent=2)+'\n')
print('Verified and summarized four native environments.')
