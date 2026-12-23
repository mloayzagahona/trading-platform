"""Shared credential and response boundary for the TP-M1 evidence probes."""

import json
import os
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import HTTPRedirectHandler, Request, build_opener


class VerificationError(RuntimeError):
    """A probe did not establish its expected evidence."""


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, request, file, status, message, headers, url):
        return None


def load_api_key(env_file: Path | None, var_name: str = "MASSIVE_API_KEY") -> str:
    if env_file is not None:
        try:
            with env_file.open(encoding="utf-8") as source:
                info = os.fstat(source.fileno())
                if info.st_uid != os.geteuid() or info.st_mode & 0o077:
                    raise VerificationError("API env file must be owner-only")
                for raw in source:
                    line = raw.strip()
                    name, separator, value = line.partition("=")
                    if separator and name.strip() == var_name:
                        key = value.strip().strip('"').strip("'")
                        if key:
                            return key
        except (OSError, UnicodeError):
            raise VerificationError("API env file could not be read") from None
    key = os.environ.get(var_name, "").strip()
    if not key:
        raise VerificationError(f"{var_name} is required")
    return key


def fetch_object(url: str, api_key: str) -> dict:
    request = Request(url, headers={"Authorization": f"Bearer {api_key}", "Accept": "application/json"})
    maximum_bytes = 8 * 1024 * 1024
    try:
        with build_opener(NoRedirect()).open(request, timeout=30) as response:
            if response.status != 200:
                raise VerificationError(f"Massive response status: HTTP {response.status}")
            data = response.read(maximum_bytes + 1)
            if len(data) > maximum_bytes:
                raise VerificationError("Massive response exceeds probe size limit")
        envelope = json.loads(data)
    except HTTPError as error:
        raise VerificationError(f"Massive request failed: HTTP {error.code}") from None
    except (URLError, OSError, ValueError):
        raise VerificationError("Massive request failed or returned invalid JSON") from None
    if not isinstance(envelope, dict) or envelope.get("status") != "OK":
        raise VerificationError("Massive response is not an OK object")
    if envelope.get("next_url") is not None:
        raise VerificationError("Probe received incomplete paginated results")
    rows = envelope.get("results")
    if not isinstance(rows, list) or not all(isinstance(row, dict) for row in rows):
        raise VerificationError("Massive results must be an array of objects")
    return envelope
