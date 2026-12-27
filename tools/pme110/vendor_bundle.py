#!/usr/bin/env python3
"""Pin and verify the Mosey and MediaTek vendor bundle used by the full package."""
from pathlib import Path
import hashlib

UPSTREAM_REPOSITORY = 'weijuns/OPAirDrop-PME110'
UPSTREAM_TAG = 'v1.1.20'
UPSTREAM_ARCHIVE = 'OPAirDrop-PME110-v1.1.20.zip'
UPSTREAM_URL = (
    f'https://github.com/{UPSTREAM_REPOSITORY}/releases/download/'
    f'{UPSTREAM_TAG}/{UPSTREAM_ARCHIVE}'
)
UPSTREAM_SHA256 = '83c3ebfa1ced2b699949d04632300a0a30205bae825d768515aadd232ff31491'

BUNDLE_DIRS = ('runtime', 'system')
BUNDLE_SHA256 = {
    # MediaTek smart-daemon runtime imported to /data/moapp on the device.
    'runtime/lib64/libmosey_daemon_ffi.so': 'ec8f58c686046788bacb628793c83c28f7659e524cf23afaf5511bf32af5447a',
    'runtime/mosey_server': 'c56a69c00500d3bf91063560e2452b4d6e216ff63b659831b3cae2f01e75d827',
    # Mosey 90343 system-privileged application, mounted from system_ext.
    'system/system_ext/priv-app/MoseyApp/base.apk': '5ba2969a43392dab75fc08efffd0863f10de9a464989eefac7d7d11059d9bac4',
    'system/system_ext/priv-app/MoseyApp/split_config.arm64_v8a.apk': '093db02d03e96958306416bea5627a244621bdbd9bd7bb87d4aa60998c7fe861',
    'system/system_ext/priv-app/MoseyApp/split_config.de.apk': '3b91a60a241cbdbcf63005e66c14a5bc1a4247bf5b4875274b948a7bf221fffc',
    'system/system_ext/priv-app/MoseyApp/split_config.en.apk': 'f173f11a902a11d70466d546bfdfd8bd3a72219bc9c6b50737adf88067841bd4',
    'system/system_ext/priv-app/MoseyApp/split_config.xxxhdpi.apk': 'ab3cd08617b6e94a61843211fe8f4d4c60f56227f915520b06cb6cb6fe5e4725',
    'system/system_ext/priv-app/MoseyApp/split_config.zh.apk': 'e646d944d04c458daff809d54c465a578b2c9881641bdac4489fe365eb72b577',
    # Permissions and VINTF manifest required by the privileged Mosey app.
    'system/etc/default-permissions/default-permissions-opairshare-mosey.xml': 'dc54bfaf8c49259c2af261a2b767b0dcccea75dec3d20f58cebe73f3bb3219a0',
    'system/system_ext/etc/permissions/privapp-permissions-opairshare-mosey.xml': '0d7e40a5c914e35e6c524ee795a933680228974edfe3e94595f1dd925dd3f9ca',
    'system/system_ext/etc/vintf/manifest/manifest_mosey.xml': '0d0a28d2f7cf396ad7c700113853a78fd083b500e778fe3d016a61a9a10f577b',
}


def sha256_file(path):
    digest = hashlib.sha256()
    with Path(path).open('rb') as handle:
        for chunk in iter(lambda: handle.read(1 << 20), b''):
            digest.update(chunk)
    return digest.hexdigest()


def verify_bundle(bundle):
    bundle = Path(bundle)
    errors = []
    for relative, expected in BUNDLE_SHA256.items():
        path = bundle / relative
        if not path.is_file():
            errors.append(f'Missing bundle file: {relative}')
            continue
        actual = sha256_file(path)
        if actual != expected:
            errors.append(f'Bundle hash mismatch: {relative} (expected {expected}, got {actual})')
    expected_files = set(BUNDLE_SHA256)
    for top in BUNDLE_DIRS:
        root = bundle / top
        if not root.is_dir():
            errors.append(f'Missing bundle directory: {top}')
            continue
        for path in sorted(root.rglob('*')):
            if not path.is_file() or path.name == '.DS_Store':
                continue
            relative = path.relative_to(bundle).as_posix()
            if relative not in expected_files:
                errors.append(f'Unexpected bundle file: {relative}')
    if errors:
        raise ValueError('\n'.join(errors))
    return len(BUNDLE_SHA256)
