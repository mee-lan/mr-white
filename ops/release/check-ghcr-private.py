"""Fail if a staging GHCR package is accessible without credentials."""

import argparse
import json
import re
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen


def check_private(repository, digest):
    token_query = urlencode({"service": "ghcr.io", "scope": f"repository:{repository}:pull"})
    endpoint = f"manifests/{digest}" if digest else "tags/list?n=1"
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
    parser.add_argument("digest", nargs="?", help="Check this manifest digest instead of the package tag list")
    args = parser.parse_args()
    if not re.fullmatch(r"[a-z0-9_-]+/[a-z0-9._-]+", args.repository):
        parser.error("expected a lowercase owner/name")
    if args.digest and not re.fullmatch(r"sha256:[0-9a-f]{64}", args.digest):
        parser.error("expected a sha256 digest")
    check_private(args.repository, args.digest)
