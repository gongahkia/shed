import copy
import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location('scm_performance', Path(__file__).with_name('test-scm-performance.py'))
perf = importlib.util.module_from_spec(spec)
spec.loader.exec_module(perf)


def result(candidate=False, latency=1.0):
    names = ['typing.hidden.Small.txt', 'typing.hidden.100KiB.txt', 'typing.hidden.1MiB.txt', 'typing.source_control_open']
    rows = [{'operation': name, 'samples_ms': [latency] * 100, 'queued_ms': [.1] * 100, 'warmup_samples_ms': [latency] * 5,
             'p95_ms': latency, 'queued_p95_ms': .1, 'first_ms': latency, 'warmups': 5} for name in names]
    rows += [{'operation': name, 'p95_ms': latency} for name in ('undo', 'redo', 'split_cycle', 'deletion', 'newline', 'caret', 'selection', 'scroll', 'buffer_switch')]
    rows += [{'operation': 'open.' + file, 'ms': 10} for file in ('Small.txt', '100KiB.txt', '1MiB.txt')]
    rows += [{'operation': 'common_settled_memory', 'values': {'used_heap_bytes': 10 * 1024 * 1024, 'threads': 20, 'open_descriptors': 20}}]
    return {'state': 'PASS', 'native_shell': 'NOT_USED', 'rows': rows, 'after_close': {'descendants': 0}, 'startup_to_completed_source_paint_jvm_ms': 1000}


def runs(pairs=3, candidate=None):
    return [{'kind': kind, 'result': copy.deepcopy(candidate if kind == 'candidate' and candidate else result(kind == 'candidate'))}
            for kind in perf.order(pairs)]


class SourceControlPerformanceToolingTest(unittest.TestCase):
    def test_order_is_bounded_and_alternates_ab_ba_ab(self):
        self.assertEqual(['baseline', 'candidate', 'candidate', 'baseline', 'baseline', 'candidate'], perf.order(3))
        for n in (0, 6):
            with self.assertRaises(ValueError):
                perf.order(n)

    def test_three_complete_pairs_pass_and_one_pair_is_only_a_pilot(self):
        self.assertEqual('PASS', perf.compare(runs())['state'])
        self.assertEqual('INSUFFICIENT_PAIRS', perf.compare(runs(1))['state'])

    def test_failed_probe_or_unexpected_native_path_is_rejected(self):
        for key, value in [('state', 'FAIL'), ('native_shell', 'USED')]:
            data = result(True)
            data[key] = value
            with self.assertRaises(ValueError):
                perf.validate_result(data, True)

    def test_duplicate_workloads_are_rejected(self):
        data = result(True)
        data['rows'].append(copy.deepcopy(data['rows'][0]))
        with self.assertRaises(ValueError):
            perf.validate_result(data, True)

    def test_nonfinite_and_forged_percentiles_are_rejected(self):
        for value in (float('nan'), -1, True, None):
            with self.assertRaises(ValueError):
                perf.finite(value)
        data = result(True)
        data['rows'][0]['p95_ms'] = .001
        with self.assertRaises(ValueError):
            perf.validate_result(data, True)

    def test_missing_warmups_or_samples_are_rejected(self):
        for key in ('samples_ms', 'queued_ms', 'warmup_samples_ms'):
            data = result(True)
            data['rows'][0][key].pop()
            with self.assertRaises(ValueError):
                perf.validate_result(data, True)

    def test_absolute_typing_gate_cannot_be_hidden_by_slow_baseline(self):
        with self.assertRaises(ValueError):
            perf.compare(runs(candidate=result(True, 17)))

    def test_large_relative_slowdown_below_absolute_target_still_fails(self):
        self.assertEqual('FAIL', perf.compare(runs(candidate=result(True, 3)))['state'])

    def test_startup_and_retained_heap_regressions_fail(self):
        startup = result(True)
        startup['startup_to_completed_source_paint_jvm_ms'] = 1500
        self.assertEqual('FAIL', perf.compare(runs(candidate=startup))['state'])
        heap = result(True)
        next(r for r in heap['rows'] if r['operation'] == 'common_settled_memory')['values']['used_heap_bytes'] += 9 * 1024 * 1024
        self.assertEqual('FAIL', perf.compare(runs(candidate=heap))['state'])

    def test_pilot_and_failed_comparisons_do_not_exit_successfully(self):
        self.assertEqual(0, perf.exit_code('PASS'))
        self.assertEqual(0, perf.exit_code('COMPILE_ONLY'))
        self.assertEqual(2, perf.exit_code('INSUFFICIENT_PAIRS'))
        self.assertEqual(1, perf.exit_code('FAIL'))

    def test_idle_qualification_requires_retirement_and_bounded_resumption(self):
        for workers, submit, completion in [(1, 1, 1), (0, 17, 1), (0, 1, 51)]:
            data = runs()
            for run in data:
                run['result']['rows'].append({'operation': 'idle_workers', 'idle_ms': 35001,
                    'after': {'shed_workers': 4 if run['kind'] == 'baseline' else workers, 'memory': {'threads': 22 if run['kind'] == 'baseline' else 18}},
                    'resume_edt_submit_ms': submit, 'resume_completion_ms': completion})
            with self.assertRaises(ValueError):
                perf.compare(data)

    def test_incomplete_pairs_are_rejected(self):
        with self.assertRaises(ValueError):
            perf.compare(runs()[:-1])


if __name__ == '__main__':
    unittest.main()
