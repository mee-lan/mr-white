"""Preserve verified results without process IDs, container names, board IDs, cookies, or private logs."""
import argparse
import json
import pathlib
import re


def mib(value):
    number, unit = re.fullmatch(r'([\d.]+)\s*(B|KiB|MiB|GiB)', value).groups()
    return float(number) * {'B': 1/2**20, 'KiB':1/1024, 'MiB':1, 'GiB':1024}[unit]


def capture(source, verification_log):
    report = json.loads(pathlib.Path(source).read_text())
    log = pathlib.Path(verification_log).read_text()
    assert report.get('projections_equal') is True
    assert 'BUILD SUCCESS' in log
    assert f"P09-OPERATIONAL verified_sql_events={report['acknowledged']} " in log
    # The immediate reading after cpu_percent() priming has no bounded interval.
    # Retain its RSS/thread samples, but exclude its CPU values in every export.
    cpu_rows = report['resources'][1:]
    assert cpu_rows, 'No bounded CPU sampling interval'
    pids = []
    for sample in report['resources']:
        for app in sample['apps']:
            if app['pid'] not in pids:
                pids.append(app['pid'])
    apps = []
    for index, pid in enumerate(pids):
        samples = [app for row in report['resources'] for app in row['apps'] if app['pid'] == pid]
        apps.append(dict(instance=index, sampled_peak_rss_mib=max(s['rss_mb'] for s in samples),
                sampled_peak_cpu_percent=max(app['cpu_percent'] for row in cpu_rows for app in row['apps'] if app['pid'] == pid), sampled_peak_threads=max(s['threads'] for s in samples)))
    containers = {}
    for row in report['container_resources']:
        for sample in row['samples']:
            used, limit = sample['MemUsage'].split(' / ')
            label = {768:'postgres',256:'redis',128:'nginx'}[round(mib(limit))]
            values = containers.setdefault(label, dict(memory_limit_mib=round(mib(limit)), sampled_peak_used_mib=0, sampled_peak_cpu_percent=0))
            values['sampled_peak_used_mib'] = max(values['sampled_peak_used_mib'], mib(used))
            values['sampled_peak_cpu_percent'] = max(values['sampled_peak_cpu_percent'], float(sample['CPUPerc'].rstrip('%')))
    result = {key:report[key] for key in ['seed','fixture','phases','verified_observers','peak_active_sse','reconnects',
            'read_errors','presence','acknowledged','same_and_cross_latency_boundary','projections_equal','browser']}
    observer_pids = []
    for row in report['resources']:
        for sample in row.get('observers', []):
            if sample['pid'] not in observer_pids:
                observer_pids.append(sample['pid'])
    observer_samples = []
    for index, pid in enumerate(observer_pids):
        values = [sample for row in report['resources'] for sample in row.get('observers', []) if sample['pid'] == pid]
        observer_samples.append(dict(worker=index, sampled_peak_rss_mib=max(s['rss_mb'] for s in values),
                sampled_peak_cpu_percent=max(sample['cpu_percent'] for row in cpu_rows for sample in row.get('observers', []) if sample['pid'] == pid)))
    if 'redis_restore_to_stable_presence_and_sse_ms' in report:
        result['redis_restore_to_stable_presence_and_sse_ms'] = report['redis_restore_to_stable_presence_and_sse_ms']
    result['measurement_version'] = report.get('measurement_version', 1)
    result['phase_start_timestamp_valid'] = report.get('measurement_version', 1) >= 2
    if not result['phase_start_timestamp_valid'] and isinstance(result.get('browser'), dict):
        result['browser']['samples_during_offered_load'] = None
    result.update(verified_sql=True, app_samples=apps, container_samples=containers, observer_samples=observer_samples,
            generator_sampled_peak_cpu_percent=max(row.get('generator_cpu_percent', 0) for row in cpu_rows),
            cpu_sampling='First process CPU interval excluded; all RSS/thread samples retained',
            generator_sampled_peak_rss_mib=max(r['generator_rss_mb'] for r in report['resources']),
            head_counts=list(report['heads'].values()), generator_nofile=report.get('generator_nofile'), app_nofile=report.get('app_nofile'))
    return result


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('source')
    parser.add_argument('verification_log')
    parser.add_argument('destination')
    args = parser.parse_args()
    result = capture(args.source, args.verification_log)
    pathlib.Path(args.destination).write_text(json.dumps(result, indent=2)+'\n')
