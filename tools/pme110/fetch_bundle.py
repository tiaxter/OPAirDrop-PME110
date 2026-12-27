#!/usr/bin/env python3
"""Fetch the pinned upstream release and extract the verified Mosey/MediaTek bundle."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import tempfile
import urllib.request
import zipfile

from vendor_bundle import (
    BUNDLE_DIRS,
    BUNDLE_SHA256,
    UPSTREAM_ARCHIVE,
    UPSTREAM_REPOSITORY,
    UPSTREAM_SHA256,
    UPSTREAM_TAG,
    UPSTREAM_URL,
    sha256_file,
    verify_bundle,
)

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_OUTPUT = ROOT / 'local-inputs/pme110-bundle'


def write_provenance(output):
    record = {
        'repository': UPSTREAM_REPOSITORY,
        'tag': UPSTREAM_TAG,
        'asset': UPSTREAM_ARCHIVE,
        'url': UPSTREAM_URL,
        'archive_sha256': UPSTREAM_SHA256,
        'files': BUNDLE_SHA256,
    }
    (output / 'PROVENANCE.json').write_text(json.dumps(record, indent=2) + '\n')


def extract_bundle(archive, output):
    with zipfile.ZipFile(archive) as bundle_zip:
        for relative, expected in BUNDLE_SHA256.items():
            try:
                data = bundle_zip.read(relative)
            except KeyError as error:
                raise SystemExit(f'Upstream archive is missing {relative}') from error
            actual = hashlib.sha256(data).hexdigest()
            if actual != expected:
                raise SystemExit(
                    f'Hash mismatch for {relative}: expected {expected}, got {actual}'
                )
            destination = output / relative
            destination.parent.mkdir(parents=True, exist_ok=True)
            destination.write_bytes(data)
            if relative == 'runtime/mosey_server':
                destination.chmod(0o755)
    verify_bundle(output)
    write_provenance(output)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument('--archive', type=Path,
                        help='use an already downloaded upstream release ZIP')
    parser.add_argument('--force', action='store_true',
                        help='replace a bundle that is already present')
    args = parser.parse_args()
    output = args.output.resolve()
    if not args.force:
        try:
            count = verify_bundle(output)
        except ValueError:
            pass
        else:
            if not (output / 'PROVENANCE.json').is_file():
                write_provenance(output)
            print(f'Verified existing vendor bundle ({count} files): {output}')
            return
    with tempfile.TemporaryDirectory(prefix='opairdrop-vendor-') as temporary:
        temporary = Path(temporary)
        archive = args.archive.expanduser().resolve() if args.archive else temporary / UPSTREAM_ARCHIVE
        if not archive.is_file():
            print(f'Downloading {UPSTREAM_URL}')
            urllib.request.urlretrieve(UPSTREAM_URL, archive)
        actual = sha256_file(archive)
        if actual != UPSTREAM_SHA256:
            raise SystemExit(
                f'Upstream archive SHA256 mismatch: expected {UPSTREAM_SHA256}, got {actual}'
            )
        output.mkdir(parents=True, exist_ok=True)
        for top in BUNDLE_DIRS:
            target = output / top
            if target.exists():
                shutil.rmtree(target)
        extract_bundle(archive, output)
    print(f'Extracted verified vendor bundle ({len(BUNDLE_SHA256)} files): {output}')


if __name__ == '__main__':
    main()
