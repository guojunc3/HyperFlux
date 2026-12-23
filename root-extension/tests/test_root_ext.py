#!/usr/bin/env python3
"""Fake Android shell harness for Smart NetworkBoost Root Extension.

Mocks Android CLI tools (settings/cmd/getprop/service/sysctl/id/pm/am/dumpsys)
and /sys/class/net + /proc/uid_stat so the POSIX shell scripts can be verified
on a Linux host without a physical device.
"""
import json
import os
import shutil
import subprocess
import sys
import tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MOD = os.path.join(ROOT, 'module')
BIN = os.path.join(MOD, 'files', 'bin')

MOCK_SETTINGS = r'''#!/usr/bin/env python3
import json, os, sys
p = os.environ['MOCK_STATE']
d = json.load(open(p))
op, ns = sys.argv[1], sys.argv[2]
if op == 'get':
    print(d.get(ns + '/' + sys.argv[3], 'null'))
elif op == 'put':
    d[ns + '/' + sys.argv[3]] = sys.argv[4]
    json.dump(d, open(p, 'w'))
elif op == 'delete':
    d.pop(ns + '/' + sys.argv[3], None)
    json.dump(d, open(p, 'w'))
elif op == 'list':
    for k, v in d.items():
        if k.startswith(ns + '/'):
            print(k[len(ns)+1:] + '=' + v)
else:
    sys.exit(2)
'''
MOCK_CMD = r'''#!/usr/bin/env python3
import sys
uids = {'com.example.downloader': '10234', 'com.miui.appstore': '10021', 'com.miui.download': '10022'}
if len(sys.argv) >= 4 and sys.argv[1] == 'package' and sys.argv[2] == 'list':
    pkg = sys.argv[-1]
    print('package:%s uid:%s' % (pkg, uids.get(pkg, '10099')))
'''
MOCK_GETPROP = r'''#!/usr/bin/env python3
import json, os, sys
p = json.load(open(os.environ['MOCK_PROPS']))
print(p.get(sys.argv[1], ''))
'''
MOCK_AM = r'''#!/usr/bin/env python3
import os, sys
with open(os.environ['MOCK_AM_LOG'], 'a') as f:
    f.write(' '.join(sys.argv[1:]) + '\n')
'''
MOCK_DUMPSYS = r'''#!/usr/bin/env python3
print('Xt stats:')
print('  uid=10022:')
print('    0 rx_bytes=98765 tx_bytes=43210')
print('  uid=10234:')
print('    0 rx_bytes=1111 tx_bytes=2222')
'''

INITIAL = {
    'secure/cloud_double_wifi_uidlist_v2': '1000,1001',
    'secure/dual_data_concurrent_limited_white_list_pkg_name': '["com.miui.appstore"]',
    'secure/dual_data_concurrent_mode_white_list_pkg_name': 'com.miui.download',
    'system/cloud_sla_whitelist': 'com.miui.appstore,com.miui.download',
    'secure/system_sla_uidlist': '1000',
    'global/multiroute_module_state': '1',
    'global/multiroute_hyperceiler_keys': 'keep-me',
    'secure/cloud_double_wifi_enable': '1',
}

CONFIG = '''[global]
enabled=1
boot_apply=0

[double_wifi]
enabled=1
packages=com.example.downloader,com.miui.download

[double_data]
enabled=1
packages=com.example.downloader

[sla]
cloud_whitelist=com.example.downloader,com.miui.download

[traffic]
sample_interval_ms=1000

[native]
reload_mode=observer
'''


def write_exec(path, text):
    with open(path, 'w') as f:
        f.write(text)
    os.chmod(path, 0o755)


def write_file(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w') as f:
        f.write(text)


def parse_kv(text):
    out = {}
    for line in text.splitlines():
        if '=' in line:
            k, v = line.split('=', 1)
            out[k] = v
    return out


def parse_lines(text):
    rows = []
    for line in text.splitlines():
        row = {}
        for tok in line.split():
            if '=' in tok:
                k, v = tok.split('=', 1)
                row[k] = v
        if row:
            rows.append(row)
    return rows


def main():
    tmp = tempfile.mkdtemp(prefix='snb-root-test-')
    try:
        mockbin = os.path.join(tmp, 'bin')
        snbroot = os.path.join(tmp, 'snbroot')
        netdir = os.path.join(tmp, 'sys-class-net')
        uidstat = os.path.join(tmp, 'proc-uid-stat')
        for d in (mockbin, snbroot, netdir, uidstat):
            os.makedirs(d)

        state = os.path.join(tmp, 'state.json')
        props = os.path.join(tmp, 'props.json')
        amlog = os.path.join(tmp, 'am.log')
        json.dump(INITIAL, open(state, 'w'))
        json.dump({
            'sys.multiroute.state': '1',
            'linkturbo_is_slad_running': '1',
            'ro.build.fingerprint': 'Xiaomi/K90/hyperos:15/OS1.0/test:user/release-keys',
        }, open(props, 'w'))

        write_exec(os.path.join(mockbin, 'settings'), MOCK_SETTINGS)
        write_exec(os.path.join(mockbin, 'cmd'), MOCK_CMD)
        write_exec(os.path.join(mockbin, 'getprop'), MOCK_GETPROP)
        write_exec(os.path.join(mockbin, 'am'), MOCK_AM)
        write_exec(os.path.join(mockbin, 'dumpsys'), MOCK_DUMPSYS)
        for name, body in [
            ('id', '#!/bin/sh\necho 0\n'),
            ('pm', '#!/bin/sh\necho package:com.xiaomi.NetworkBoost\n'),
            ('pidof', '#!/bin/sh\necho 4321\n'),
            ('service', '#!/bin/sh\necho "1000 sla: com.xiaomi.NetworkBoost.slaservice"\necho "1000 multiroute: com.xiaomi.MultiRoute"\n'),
            ('sysctl', '#!/bin/sh\necho "net.mptcp.enabled = 1"\n'),
        ]:
            write_exec(os.path.join(mockbin, name), body)

        # Fake sysfs network interfaces: wlan0 complete, wlan1 partial, rmnet_data0 complete, tun0 missing stats
        write_file(os.path.join(netdir, 'wlan0', 'statistics', 'rx_bytes'), '1000\n')
        write_file(os.path.join(netdir, 'wlan0', 'statistics', 'tx_bytes'), '2000\n')
        write_file(os.path.join(netdir, 'wlan1', 'statistics', 'tx_bytes'), '300\n')
        write_file(os.path.join(netdir, 'rmnet_data0', 'statistics', 'rx_bytes'), '5000\n')
        write_file(os.path.join(netdir, 'rmnet_data0', 'statistics', 'tx_bytes'), '6000\n')
        os.makedirs(os.path.join(netdir, 'tun0'))
        os.makedirs(os.path.join(netdir, 'lo'))

        # Fake /proc/uid_stat: 10234 present, 10022 absent -> netstats fallback
        write_file(os.path.join(uidstat, '10234', 'tcp_rcv'), '111\n')
        write_file(os.path.join(uidstat, '10234', 'tcp_snd'), '222\n')

        env = os.environ.copy()
        env['PATH'] = mockbin + ':' + env['PATH']
        env['MOCK_STATE'] = state
        env['MOCK_PROPS'] = props
        env['MOCK_AM_LOG'] = amlog
        env['SNB_ROOT_OVERRIDE'] = snbroot
        env['SNB_MODDIR_OVERRIDE'] = MOD
        env['SNB_NET_DIR_OVERRIDE'] = netdir
        env['SNB_UID_STAT_OVERRIDE'] = uidstat
        cfg = os.path.join(snbroot, 'config.ini')
        write_file(cfg, CONFIG)
        # Simulate a file owned by the main APK in the shared directory
        write_file(os.path.join(snbroot, 'apk_state.dat'), 'keep\n')

        def run(script, *args, extra_env=None):
            path = os.path.join(BIN, script) if script.startswith('snb-') else os.path.join(MOD, script)
            e = env.copy()
            if extra_env:
                e.update(extra_env)
            return subprocess.run(['/bin/sh', path] + list(args),
                                  env=e, capture_output=True, text=True)

        def settings():
            return json.load(open(state))

        # 0. POSIX syntax check on all shipped scripts
        for f in ['customize.sh', 'post-fs-data.sh', 'service.sh',
                  'META-INF/com/google/android/update-binary',
                  'files/bin/snb-root', 'files/bin/snb-traffic']:
            p = os.path.join(MOD, f)
            assert subprocess.run(['sh', '-n', p], capture_output=True).returncode == 0, f
        print('PASS: sh -n on all scripts')

        # 1. help / unknown command
        assert run('snb-root', 'help').returncode == 0
        assert run('snb-root', 'bogus').returncode == 1
        print('PASS: help and unknown command')

        # 2. status is read-only before apply
        before = settings()
        r = run('snb-root', 'status')
        assert r.returncode == 0, r.stdout + r.stderr
        assert 'applied: no' in r.stdout and 'backups: 0' in r.stdout
        assert 'global_routing_modified: 0' in r.stdout and 'watchdog_running: 0' in r.stdout
        assert settings() == before
        print('PASS: status before apply is read-only')

        # 3. initial apply merges configured packages ONLY, never removes existing entries
        r = run('snb-root', 'apply')
        assert r.returncode == 0, r.stdout + r.stderr
        d = settings()
        assert d['secure/cloud_double_wifi_uidlist_v2'] == '1000,1001,10234,10022', d['secure/cloud_double_wifi_uidlist_v2']
        assert d['secure/dual_data_concurrent_limited_white_list_pkg_name'] == '["com.miui.appstore","com.example.downloader"]'
        assert d['secure/dual_data_concurrent_mode_white_list_pkg_name'] == 'com.miui.download,com.example.downloader'
        assert d['system/cloud_sla_whitelist'] == 'com.miui.appstore,com.miui.download,com.example.downloader'
        assert d['secure/system_sla_uidlist'] == '1000,10234,10022'
        for k, v in INITIAL.items():
            if k.startswith('global/'):
                assert d[k] == v, k
        assert d['secure/cloud_double_wifi_enable'] == '1'
        journal = os.path.join(snbroot, 'journal.txt')
        assert os.path.isfile(journal) and 'system|cloud_sla_whitelist|' in open(journal).read()
        backups = os.path.join(snbroot, 'backup')
        for k, v in INITIAL.items():
            if k.startswith('global/') or k == 'secure/cloud_double_wifi_enable':
                continue
            fn = os.path.join(backups, k.replace('/', '.'))
            assert os.path.isfile(fn), fn
            assert open(fn).read() == '# existed=1\n' + v + '\n', (fn, open(fn).read())
        print('PASS: initial apply merges, respects MultiRoute keys, backs up exact originals and writes journal')

        # 4. status stays read-only after apply
        applied_state = settings()
        r = run('snb-root', 'status')
        assert 'applied: yes' in r.stdout and 'journal_entries: 5' in r.stdout, r.stdout
        assert settings() == applied_state
        print('PASS: status after apply is read-only')

        # 5. cloud overwrite guard via explicit apply (no watchdog); backup preserved
        d = settings()
        for k in ['secure/cloud_double_wifi_uidlist_v2', 'system/cloud_sla_whitelist']:
            d[k] = INITIAL[k]
        json.dump(d, open(state, 'w'))
        assert run('snb-root', 'apply').returncode == 0
        d = settings()
        assert '10234' in d['secure/cloud_double_wifi_uidlist_v2']
        assert 'com.example.downloader' in d['system/cloud_sla_whitelist']
        assert open(os.path.join(backups, 'secure.cloud_double_wifi_uidlist_v2')).read() == \
            '# existed=1\n' + INITIAL['secure/cloud_double_wifi_uidlist_v2'] + '\n'
        print('PASS: cloud overwrite guard restores target app on explicit apply')

        # 6. exact restore + journal deletion
        r = run('snb-root', 'restore')
        assert r.returncode == 0, r.stdout + r.stderr
        assert settings() == INITIAL, settings()
        assert not os.path.exists(journal)
        assert not os.path.exists(backups)
        assert os.path.isfile(cfg)
        assert os.path.isfile(os.path.join(snbroot, 'apk_state.dat'))
        print('PASS: restore reverses exact originals and deletes journal')

        # 7. uninstall restores, removes own config/backup, leaves APK state intact
        assert run('snb-root', 'apply').returncode == 0
        assert run('snb-root', 'uninstall').returncode == 0
        assert settings() == INITIAL, settings()
        assert not os.path.exists(journal) and not os.path.exists(backups) and not os.path.exists(cfg)
        assert os.path.isfile(os.path.join(snbroot, 'apk_state.dat'))
        print('PASS: uninstall restores and removes only own config/backup')

        # 8. global disable -> no-op
        write_file(cfg, CONFIG.replace('enabled=1', 'enabled=0', 1))
        assert run('snb-root', 'apply').returncode == 0
        assert settings() == INITIAL
        assert not os.path.exists(journal) and not os.path.exists(backups)
        print('PASS: global disable is a no-op')

        # 9. traffic parsing with missing files + uid_stat + dumpsys fallback + repeated samples
        write_file(cfg, CONFIG)
        r = run('snb-root', 'traffic')
        assert r.returncode == 0, r.stdout + r.stderr
        rows = parse_lines(r.stdout)
        by_iface = {row['iface']: row for row in rows if 'iface' in row}
        by_uid = {row['uid']: row for row in rows if 'uid' in row}
        assert 'wlan0' in by_iface, r.stdout + r.stderr
        assert by_iface['wlan0']['source'] == 'sysfs' and by_iface['wlan0']['rx_bytes'] == '1000' and by_iface['wlan0']['tx_bytes'] == '2000'
        assert by_iface['wlan1']['source'] == 'partial' and by_iface['wlan1']['rx_bytes'] == 'NA' and by_iface['wlan1']['tx_bytes'] == '300'
        assert by_iface['rmnet_data0']['source'] == 'sysfs' and by_iface['rmnet_data0']['rx_bytes'] == '5000'
        assert by_iface['tun0']['source'] == 'missing' and by_iface['tun0']['rx_bytes'] == 'NA'
        assert by_uid['10234']['source'] == 'uid_stat' and by_uid['10234']['tcp_rcv_bytes'] == '111' and by_uid['10234']['tcp_snd_bytes'] == '222'
        assert by_uid['10022']['source'] == 'netstats' and by_uid['10022']['tcp_rcv_bytes'] == '98765'
        assert all('timestamp=' in line for line in r.stdout.splitlines())
        print('PASS: traffic one-shot parsing with sysfs/partial/missing + uid_stat/netstats')

        r = run('snb-root', 'traffic', '1', '2')
        assert r.returncode == 0, r.stdout + r.stderr
        rows = parse_lines(r.stdout)
        wlan0 = [row for row in rows if row.get('iface') == 'wlan0']
        assert len(wlan0) == 2
        assert wlan0[0]['delta_rx_bytes'] == 'NA'
        assert wlan0[1]['delta_rx_bytes'] == '0' and wlan0[1]['delta_tx_bytes'] == '0'
        assert len([row for row in rows if row.get('uid') == '10234']) == 2
        print('PASS: repeated traffic sampling with deltas')

        # 10. probe (machine-readable key=value)
        r = run('snb-root', 'probe')
        assert r.returncode == 0, r.stdout + r.stderr
        p = parse_kv(r.stdout)
        assert p['root_uid'] == '0'
        assert p['sys.multiroute.state'] == '1'
        assert p['global/multiroute_module_state'] == '1'
        assert p['linkturbo_is_slad_running'] == '1'
        assert p['net.mptcp.enabled'] == '1'
        assert p['ro.build.fingerprint'] == 'Xiaomi/K90/hyperos:15/OS1.0/test:user/release-keys'
        assert p['sla_service_present'] == '1' and 'slaservice' in p['sla_services']
        for iface in ['wlan0', 'wlan1', 'rmnet_data0', 'tun0']:
            assert iface in p['interfaces'].split()
        print('PASS: probe reports required key=value capability facts')

        # 11. sla indicator, no physical concurrency claim
        r = run('snb-root', 'sla')
        assert r.returncode == 0
        s = parse_kv(r.stdout)
        assert s['isSladRunning'] == '1'
        assert s['slad_service_present'] == '1'
        assert s['concurrency_claimed'] == '0' and s['physical_concurrency_verified'] == '0'
        print('PASS: sla reports indicators without claiming concurrency')

        # 12. boot scripts: post-fs-data restores if applied; service.sh one-shot guard
        assert run('snb-root', 'apply').returncode == 0
        d = settings()
        d['secure/cloud_double_wifi_uidlist_v2'] = '1000,1001'
        json.dump(d, open(state, 'w'))
        r = run('post-fs-data.sh')
        assert r.returncode == 0 and settings() == INITIAL, settings()
        print('PASS: post-fs-data.sh restores previous apply on boot, no daemon')

        write_file(cfg, CONFIG.replace('boot_apply=0', 'boot_apply=1'))
        r = run('service.sh')
        assert r.returncode == 0 and 'com.example.downloader' in settings()['system/cloud_sla_whitelist']
        print('PASS: service.sh one-shot apply when enabled=1 and boot_apply=1')

        run('snb-root', 'restore')
        write_file(cfg, CONFIG.replace('enabled=1', 'enabled=0', 1).replace('boot_apply=0', 'boot_apply=1'))
        assert run('service.sh').returncode == 0 and settings() == INITIAL
        print('PASS: service.sh no-op when global disabled')

        # 13. reload_mode=restart is explicit opt-in only
        assert not os.path.exists(amlog)
        write_file(cfg, CONFIG.replace('reload_mode=observer', 'reload_mode=restart'))
        assert run('snb-root', 'apply').returncode == 0
        assert 'force-stop com.xiaomi.NetworkBoost' in open(amlog).read()
        print('PASS: reload_mode=restart force-stops NetworkBoost SLA only when configured')

        print('ALL LOCAL TESTS PASSED')
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


if __name__ == '__main__':
    main()
