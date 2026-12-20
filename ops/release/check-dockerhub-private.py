"""Check Docker Hub repository visibility or deny anonymous access to a manifest."""

import argparse
import json
import os
import re
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen


def check_package_visibility(repository, token):
    owner, package = repository.split("/")
    login = Request(
        "https://hub.docker.com/v2/auth/token",
        data=json.dumps({"identifier": owner, "secret": token}).encode(),
        headers={"Content-Type": "application/json"},
    )
    try:
        with urlopen(login, timeout=15) as response:
            access_token = json.load(response)["access_token"]
    except HTTPError as error:
        raise SystemExit(f"Docker Hub API authentication failed (HTTP {error.code})") from None

    request = Request(
        f"https://hub.docker.com/v2/namespaces/{owner}/repositories/{package}",
        headers={"Authorization": f"Bearer {access_token}"},
    )
    try:
        with urlopen(request, timeout=15) as response:
            private = json.load(response).get("is_private")
    except HTTPError as error:
        raise SystemExit(f"Could not read Docker Hub repository visibility for {repository}: HTTP {error.code}") from None
    if private is not True:
        raise SystemExit(f"Refusing to publish to {repository}: Docker Hub did not report private visibility")
    print(f"Docker Hub reports private repository visibility for {repository}")


def check_private(repository, digest):
    token_query = urlencode({"service": "registry.docker.io", "scope": f"repository:{repository}:pull"})
    endpoint = f"manifests/{digest}"
    try:
        with urlopen(f"https://auth.docker.io/token?{token_query}", timeout=15) as response:
            anonymous_token = json.load(response)["token"]
        request = Request(
            f"https://registry-1.docker.io/v2/{repository}/{endpoint}",
            headers={
                "Authorization": f"Bearer {anonymous_token}",
                "Accept": "application/vnd.oci.image.index.v1+json, "
                "application/vnd.oci.image.manifest.v1+json, "
                "application/vnd.docker.distribution.manifest.list.v2+json, "
                "application/vnd.docker.distribution.manifest.v2+json",
            },
        )
        with urlopen(request, timeout=15):
            raise SystemExit(f"Anonymous Docker Hub access unexpectedly succeeded for {repository}/{endpoint}")
    except HTTPError as error:
        if error.code not in (401, 403):
            raise SystemExit(f"Could not verify Docker Hub privacy for {repository}/{endpoint}: HTTP {error.code}") from None
        print(f"Docker Hub denied anonymous access to {repository}/{endpoint} (HTTP {error.code})")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("repository", help="Docker Hub repository in owner/name form")
    parser.add_argument("digest", nargs="?", help="Published manifest digest for the anonymous access check")
    parser.add_argument("--before-publish", action="store_true", help="Check repository metadata with DOCKERHUB_TOKEN")
    args = parser.parse_args()
    if not re.fullmatch(r"[a-z0-9_-]+/[a-z0-9._-]+", args.repository):
        parser.error("expected a lowercase owner/name")
    if args.before_publish:
        if args.digest:
            parser.error("the metadata check does not take a digest")
        token = os.environ.get("DOCKERHUB_TOKEN")
        if not token:
            parser.error("the metadata check requires DOCKERHUB_TOKEN")
        check_package_visibility(args.repository, token)
    else:
        if not args.digest or not re.fullmatch(r"sha256:[0-9a-f]{64}", args.digest):
            parser.error("expected a sha256 digest")
        check_private(args.repository, args.digest)
