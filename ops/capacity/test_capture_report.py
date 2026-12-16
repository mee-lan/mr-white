"""Resource peaks must exclude the CPU sampler's unbounded first interval."""
import json
import pathlib
import tempfile
import unittest

from capture_report import capture


class CaptureReportTest(unittest.TestCase):
    def test_ignores_initial_cpu_reading_but_keeps_initial_memory_peak(self):
        report = dict.fromkeys(['seed', 'fixture', 'phases', 'verified_observers', 'peak_active_sse',
                'reconnects', 'read_errors', 'presence', 'same_and_cross_latency_boundary', 'browser'])
        report.update(projections_equal=True, acknowledged=3, heads={'synthetic-board': 3}, container_resources=[])
        report['resources'] = [dict(apps=[dict(pid=1, rss_mb=500, cpu_percent=9999, threads=50)],
                observers=[dict(pid=2, rss_mb=80, cpu_percent=9999)], generator_cpu_percent=9999,
                generator_rss_mb=100), dict(apps=[dict(pid=1, rss_mb=450, cpu_percent=42, threads=40)],
                observers=[dict(pid=2, rss_mb=70, cpu_percent=35)], generator_cpu_percent=25,
                generator_rss_mb=90)]
        with tempfile.TemporaryDirectory() as directory:
            source = pathlib.Path(directory)/'report.json'
            log = pathlib.Path(directory)/'verify.log'
            source.write_text(json.dumps(report))
            log.write_text('P09-OPERATIONAL verified_sql_events=3 report=fixture\nBUILD SUCCESS\n')
            result = capture(source, log)
        self.assertEqual(result['app_samples'][0]['sampled_peak_cpu_percent'], 42)
        self.assertEqual(result['observer_samples'][0]['sampled_peak_cpu_percent'], 35)
        self.assertEqual(result['generator_sampled_peak_cpu_percent'], 25)
        self.assertEqual(result['app_samples'][0]['sampled_peak_rss_mib'], 500)
        self.assertEqual(result['observer_samples'][0]['sampled_peak_rss_mib'], 80)
        self.assertEqual(result['generator_sampled_peak_rss_mib'], 100)


if __name__ == '__main__':
    unittest.main()
