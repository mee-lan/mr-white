"""Fail if a staging GHCR package is accessible without credentials."""

import argparse
import json
import os
import re
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen


def check_package_visibility(repository, token):
    owner, package = repository.split("/")
    request = Request(
        f"https://api.github.com/users/{owner}/packages/container/{package}",
        headers={
            "Accept": "application/vnd.github+json",
            "Authorization": f"Bearer {token}",
            "X-GitHub-Api-Version": "2022-11-28",
        },
    )
    try:
        with urlopen(request, timeout=15) as response:
            visibility = json.load(response).get("visibility")
    except HTTPError as error:
        if error.code != 404:
            raise SystemExit(f"Could not read package visibility for {repository}: HTTP {error.code}") from error
        print(f"No package found in GitHub metadata for {repository} (HTTP 404); new GHCR packages default to private")
        return
    if visibility != "private":
        raise SystemExit(f"Refusing to publish to {repository}: GitHub reports visibility {visibility!r}")
    print(f"GitHub reports private package visibility for {repository}")


def check_private(repository, digest):
    token_query = urlencode({"service": "ghcr.io", "scope": f"repository:{repository}:pull"})
    endpoint = f"manifests/{digest}"
    try:
        with urlopen(f"https://ghcr.io/token?{token_query}", timeout=15) as response:
            anonymous_token = json.load(response)["token"]
        request = Request(
            f"https://ghcr.io/v2/{repository}/{endpoint}",
            headers={
                "Authorization": f"Bearer {anonymous_token}",
                "Accept": "application/vnd.oci.image.index.v1+json, "
                "application/vnd.oci.image.manifest.v1+json, "
                "application/vnd.docker.distribution.manifest.list.v2+json, "
                "application/vnd.docker.distribution.manifest.v2+json",
            },
        )
        with urlopen(request, timeout=15):
            raise SystemExit(f"Anonymous GHCR access unexpectedly succeeded for {repository}/{endpoint}")
    except HTTPError as error:
        if error.code not in (401, 403):
            raise SystemExit(f"Could not verify GHCR privacy for {repository}/{endpoint}: HTTP {error.code}") from error
        print(f"GHCR denied anonymous access to {repository}/{endpoint} (HTTP {error.code})")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("repository", help="GHCR repository in owner/name form")
    parser.add_argument("digest", nargs="?", help="Published manifest digest for the anonymous access check")
    parser.add_argument("--before-publish", action="store_true", help="Check package metadata with GHCR_TOKEN")
    args = parser.parse_args()
    if not re.fullmatch(r"[a-z0-9_-]+/[a-z0-9._-]+", args.repository):
        parser.error("expected a lowercase owner/name")
    if args.before_publish:
        if args.digest:
            parser.error("the metadata check does not take a digest")
        token = os.environ.get("GHCR_TOKEN")
        if not token:
            parser.error("the metadata check requires GHCR_TOKEN")
        check_package_visibility(args.repository, token)
    else:
        if not args.digest or not re.fullmatch(r"sha256:[0-9a-f]{64}", args.digest):
            parser.error("expected a sha256 digest")
        check_private(args.repository, args.digest)
