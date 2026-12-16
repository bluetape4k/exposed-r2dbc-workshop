#!/usr/bin/env python3
"""Verify fallback provenance for artifacts without Maven Central SHA-256 sidecars."""

from __future__ import annotations

import hashlib
import os
import re
import subprocess
import sys
import tempfile
from dataclasses import dataclass
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen


@dataclass(frozen=True)
class Artifact:
    label: str
    url: str
    expected_sha256: str
    signer_fingerprint: str
    signer_name: str
    key_url: str


ARTIFACTS = (
    Artifact(
        label="h2-2.4.240.jar",
        url="https://repo.maven.apache.org/maven2/com/h2database/h2/2.4.240/h2-2.4.240.jar",
        expected_sha256="29b70e427cc1c40cdc376283adbb0cc62853073797bb5fe5761f81fe73d57ce0",
        signer_fingerprint="CF6FCDD747FD9C32304B180B58BD11D32974088F",
        signer_name="Thomas Mueller Graf",
        key_url="https://keys.openpgp.org/vks/v1/by-fingerprint/CF6FCDD747FD9C32304B180B58BD11D32974088F",
    ),
    Artifact(
        label="h2-2.4.240.pom",
        url="https://repo.maven.apache.org/maven2/com/h2database/h2/2.4.240/h2-2.4.240.pom",
        expected_sha256="27af4b7805856b3170d587e0a02caac93d421f875cfc9497dbf5ffd7f3247a4a",
        signer_fingerprint="CF6FCDD747FD9C32304B180B58BD11D32974088F",
        signer_name="Thomas Mueller Graf",
        key_url="https://keys.openpgp.org/vks/v1/by-fingerprint/CF6FCDD747FD9C32304B180B58BD11D32974088F",
    ),
    Artifact(
        label="kotlin-plugin-marker-2.4.0.pom",
        url="https://repo.maven.apache.org/maven2/org/jetbrains/kotlin/jvm/org.jetbrains.kotlin.jvm.gradle.plugin/2.4.0/org.jetbrains.kotlin.jvm.gradle.plugin-2.4.0.pom",
        expected_sha256="d0bdc80cf58cfe204e21d6e2dbcb5045fccb4797b23ad99afe29b668f99e177f",
        signer_fingerprint="6F538074CCEBF35F28AF9B066A0975F8B1127B83",
        signer_name="Kotlin Release",
        key_url="https://keys.openpgp.org/vks/v1/by-fingerprint/6F538074CCEBF35F28AF9B066A0975F8B1127B83",
    ),
    Artifact(
        label="r2dbc-pool-1.0.2.RELEASE.jar",
        url="https://repo.maven.apache.org/maven2/io/r2dbc/r2dbc-pool/1.0.2.RELEASE/r2dbc-pool-1.0.2.RELEASE.jar",
        expected_sha256="a47438b2bbbdcc6fcb6d4ac831cb27a5ea002de092551174692c5a53ec7c85f7",
        signer_fingerprint="EF6AD6684034B0CB67A9B5714406B84C1661DCD1",
        signer_name="Mark Paluch",
        key_url="https://keys.openpgp.org/vks/v1/by-fingerprint/EF6AD6684034B0CB67A9B5714406B84C1661DCD1",
    ),
    Artifact(
        label="r2dbc-pool-1.0.2.RELEASE.pom",
        url="https://repo.maven.apache.org/maven2/io/r2dbc/r2dbc-pool/1.0.2.RELEASE/r2dbc-pool-1.0.2.RELEASE.pom",
        expected_sha256="4f35ba4d238293c893d3a8249dceb5ffbd00d48cd03ad4a6f8f4b62c97ab204a",
        signer_fingerprint="EF6AD6684034B0CB67A9B5714406B84C1661DCD1",
        signer_name="Mark Paluch",
        key_url="https://keys.openpgp.org/vks/v1/by-fingerprint/EF6AD6684034B0CB67A9B5714406B84C1661DCD1",
    ),
)


def fetch(url: str, *, allow_404: bool = False) -> bytes | None:
    request = Request(url, headers={"User-Agent": "bluetape4k-consumer-provenance/1"})
    try:
        with urlopen(request, timeout=30) as response:
            return response.read()
    except HTTPError as error:
        if allow_404 and error.code == 404:
            return None
        raise RuntimeError(f"HTTP {error.code} while fetching {url}") from error
    except URLError as error:
        raise RuntimeError(f"network error while fetching {url}: {error.reason}") from error


def parse_sidecar(data: bytes, width: int, url: str) -> str:
    match = re.search(rf"\b([0-9a-fA-F]{{{width}}})\b", data.decode("utf-8", "replace"))
    if match is None:
        raise RuntimeError(f"no {width}-character digest in {url}")
    return match.group(1).lower()


def verify_signature(artifact: Artifact, data: bytes, signature: bytes, key: bytes, home: Path) -> None:
    artifact_path = home / artifact.label
    signature_path = home / f"{artifact.label}.asc"
    key_path = home / f"{artifact.label}.key"
    artifact_path.write_bytes(data)
    signature_path.write_bytes(signature)
    key_path.write_bytes(key)

    environment = os.environ.copy()
    environment["GNUPGHOME"] = str(home / "gnupg")
    Path(environment["GNUPGHOME"]).mkdir(mode=0o700, exist_ok=True)
    imported = subprocess.run(
        ["gpg", "--batch", "--no-options", "--import", str(key_path)],
        check=False,
        capture_output=True,
        text=True,
        env=environment,
    )
    listed = subprocess.run(
        ["gpg", "--batch", "--no-options", "--with-colons", "--list-keys", artifact.signer_fingerprint],
        check=False,
        capture_output=True,
        text=True,
        env=environment,
    )
    if artifact.signer_fingerprint not in listed.stdout:
        raise RuntimeError(
            f"could not import pinned key for {artifact.label}: {imported.stderr.strip()}"
        )

    verified = subprocess.run(
        [
            "gpg",
            "--batch",
            "--no-options",
            "--status-fd",
            "1",
            "--verify",
            str(signature_path),
            str(artifact_path),
        ],
        check=False,
        capture_output=True,
        text=True,
        env=environment,
    )
    status_lines = verified.stdout.splitlines()
    valid_fingerprints = [line.split()[2] for line in status_lines if line.startswith("[GNUPG:] VALIDSIG ")]
    good_signatures = [line for line in status_lines if line.startswith("[GNUPG:] GOODSIG ")]
    if verified.returncode != 0 or artifact.signer_fingerprint not in valid_fingerprints:
        raise RuntimeError(
            f"invalid PGP signature for {artifact.label}: {verified.stderr.strip()}\n"
            f"status={status_lines}"
        )
    if not any(artifact.signer_name in line for line in good_signatures):
        raise RuntimeError(f"unexpected PGP signer for {artifact.label}: {good_signatures}")


def verify_artifact(artifact: Artifact, home: Path) -> None:
    data = fetch(artifact.url)
    assert data is not None
    actual_sha256 = hashlib.sha256(data).hexdigest()
    if actual_sha256 != artifact.expected_sha256:
        raise RuntimeError(
            f"SHA-256 drift for {artifact.label}: expected {artifact.expected_sha256}, got {actual_sha256}"
        )

    sha256_url = f"{artifact.url}.sha256"
    sha256_sidecar = fetch(sha256_url, allow_404=True)
    if sha256_sidecar is not None:
        published_sha256 = parse_sidecar(sha256_sidecar, 64, sha256_url)
        if published_sha256 != actual_sha256:
            raise RuntimeError(f"SHA-256 sidecar mismatch for {artifact.label}")
        sha256_mode = "sha256+sha1+pgp"
    else:
        sha256_mode = "sha1+pgp-fallback"

    sha1_url = f"{artifact.url}.sha1"
    sha1_sidecar = fetch(sha1_url)
    actual_sha1 = hashlib.sha1(data).hexdigest()
    if parse_sidecar(sha1_sidecar, 40, sha1_url) != actual_sha1:
        raise RuntimeError(f"SHA-1 sidecar mismatch for {artifact.label}")

    signature_url = f"{artifact.url}.asc"
    signature = fetch(signature_url)
    key = fetch(artifact.key_url)
    assert signature is not None and key is not None
    verify_signature(artifact, data, signature, key, home)
    print(
        f"PROVENANCE_OK:{artifact.label}:mode={sha256_mode}:sha1={actual_sha1}:"
        f"sha256={actual_sha256}:fingerprint={artifact.signer_fingerprint}"
    )


def main() -> int:
    with tempfile.TemporaryDirectory(prefix="bluetape4k-provenance-") as directory:
        home = Path(directory)
        try:
            for artifact in ARTIFACTS:
                verify_artifact(artifact, home)
        except RuntimeError as error:
            print(f"PROVENANCE_FAILED:{error}", file=sys.stderr)
            return 1
    print("UPSTREAM_PROVENANCE_OK:sha256-or-sha1-plus-pgp")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
