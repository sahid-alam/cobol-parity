"""AI providers. Claude only for now: the Anthropic API (ANTHROPIC_API_KEY) or the `claude` CLI."""

from __future__ import annotations

import json
import os
import shutil
import subprocess
import tempfile
import urllib.error
import urllib.request

DEFAULT_MODEL = "claude-sonnet-5-5"
TIMEOUT = 1200


class LLMError(RuntimeError):
    pass


class Claude:
    """Uses the Anthropic Messages API when ANTHROPIC_API_KEY is set, else the logged-in `claude` CLI."""

    def __init__(self, model: str = DEFAULT_MODEL, effort: str = "medium"):
        self.model = model
        self.effort = effort
        self.key = os.environ.get("ANTHROPIC_API_KEY")
        if not self.key and not shutil.which("claude"):
            raise LLMError("no Claude access: set ANTHROPIC_API_KEY or install and log in to the `claude` CLI")

    @property
    def via(self) -> str:
        return "anthropic-api" if self.key else "claude-cli"

    def complete(self, prompt: str) -> str:
        return self._api(prompt) if self.key else self._cli(prompt)

    def _api(self, prompt: str) -> str:
        body = json.dumps({
            "model": self.model, "max_tokens": 64000, "stream": True,
            "messages": [{"role": "user", "content": prompt}],
        }).encode()
        req = urllib.request.Request(
            "https://api.anthropic.com/v1/messages", data=body, method="POST",
            headers={"x-api-key": self.key, "anthropic-version": "2023-06-01",
                     "content-type": "application/json"})
        out = []
        try:
            with urllib.request.urlopen(req, timeout=TIMEOUT) as resp:
                for raw in resp:
                    line = raw.decode("utf-8", "replace").strip()
                    if not line.startswith("data:"):
                        continue
                    ev = json.loads(line[5:])
                    if ev.get("type") == "content_block_delta" and ev["delta"].get("type") == "text_delta":
                        out.append(ev["delta"]["text"])
                    elif ev.get("type") == "error":
                        raise LLMError(str(ev.get("error")))
        except urllib.error.HTTPError as e:
            raise LLMError(f"Anthropic API {e.code}: {e.read().decode()[:500]}") from e
        except urllib.error.URLError as e:
            raise LLMError(f"Anthropic API unreachable: {e}") from e
        return "".join(out)

    def _cli(self, prompt: str) -> str:
        cmd = ["claude", "-p", "--model", self.model, "--effort", self.effort,
               "--output-format", "json", "--tools", "", "--no-session-persistence",
               "--strict-mcp-config", "--setting-sources", ""]
        with tempfile.TemporaryDirectory(prefix="c2j-") as cwd:
            try:
                proc = subprocess.run(cmd, input=prompt, capture_output=True, text=True,
                                      timeout=TIMEOUT, cwd=cwd)
            except subprocess.TimeoutExpired as e:
                raise LLMError(f"claude timed out after {TIMEOUT}s") from e
        if proc.returncode != 0:
            raise LLMError(f"claude rc {proc.returncode}: {(proc.stderr or proc.stdout)[-600:]}")
        try:
            data = json.loads(proc.stdout)
        except ValueError as e:
            raise LLMError(f"claude returned no JSON: {proc.stdout[-400:]}") from e
        if data.get("is_error") or not isinstance(data.get("result"), str):
            raise LLMError(f"claude error: {str(data.get('result') or data)[:600]}")
        return data["result"]
