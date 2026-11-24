#!/usr/bin/env python3
"""The minimal environment of the single held-out LLM run (owner: experiment-engineer; P16-WO-01
follow-ups; rule p16-held-out-env/2). Prints NAME=VALUE lines, one per variable, in a fixed order;
with --provenance, one JSON object instead (what the wrapper writes into its output before the run).
Reads two committed files only; no network, no AWS, no key: the Anthropic key is read by the entry
from Secrets Manager with the human's exported short-lived environment values and never passes
through here.

HeldOutLlmEvaluationMain (WO-01d round 2) refuses (exit 3) any SCHOLARCHAIN_* variable outside its
allowlist, so the wrapper exports exactly ALLOWLIST and nothing else.

Four values are READ from committed files (fail closed, exit 2, when a file disagrees with the value
the entry expects):
  SCHOLARCHAIN_MODELS_ANTHROPIC_MODEL_ID        the frozen config's model.modelId
  SCHOLARCHAIN_MODELS_SYNTHESIS_MODEL           course.tfvars app_config models.synthesisModel
  SCHOLARCHAIN_MODELS_VERIFICATION_MODEL        course.tfvars app_config models.verificationModel
  SCHOLARCHAIN_APPLICATION_REGION               course.tfvars region
Six are CONSTANTS of this file (review C finding 4: not derived):
  SCHOLARCHAIN_MODELS_LLM_PROVIDER              anthropic (the D2b path)
  SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS        120000 (the Phase 15 entity-resolution task value)
  SCHOLARCHAIN_MODELS_MAX_RETRIES               2
  SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS         16000 (the Phase 15 entity-resolution task value)
  SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID  scholarchain-course/anthropic (the targeted
                                                plan's key-store name, as the orchestrator gave it)
  SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER        local (no Voyage key is read)
Checks: the frozen config is status FROZEN; the three model values are claude-haiku-5-5; its
adjudication.timeoutMillis is 435000 (what 120000 ms with 2 retries derives to in the entry; the
entry re-derives it and refuses a mismatch itself); the region is us-east-1.
"""

import argparse
import datetime
import json
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import p16lib as L  # noqa: E402

RULE = "p16-held-out-env/2"
CONFIG = "modules/entity-resolution/src/main/resources/evaluation/held-out-llm-evaluation-p16.json"
TFVARS = "infra/terraform/envs/course/course.tfvars"
MODEL = "claude-haiku-5-5"
REGION = "us-east-1"
TIMEOUT_MS, RETRIES, DERIVED_TIMEOUT_MS = "120000", "2", 435000
KEY_STORE_NAME = "scholarchain-course/anthropic"
ALLOWLIST = (
    "SCHOLARCHAIN_MODELS_LLM_PROVIDER", "SCHOLARCHAIN_MODELS_ANTHROPIC_MODEL_ID", "SCHOLARCHAIN_MODELS_SYNTHESIS_MODEL",
    "SCHOLARCHAIN_MODELS_VERIFICATION_MODEL", "SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS", "SCHOLARCHAIN_MODELS_MAX_RETRIES",
    "SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS", "SCHOLARCHAIN_APPLICATION_REGION",
    "SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID", "SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER")
READ_FROM_FILES = ("SCHOLARCHAIN_MODELS_ANTHROPIC_MODEL_ID", "SCHOLARCHAIN_MODELS_SYNTHESIS_MODEL",
                   "SCHOLARCHAIN_MODELS_VERIFICATION_MODEL", "SCHOLARCHAIN_APPLICATION_REGION")


def tfvar(text, key):
    m = re.search(r'^\s*"?%s"?\s*=\s*"([^"]*)"' % re.escape(key), text, re.M)
    return m.group(1) if m else None


def derive(config_path, tfvars_path):
    c = L.load_json(config_path)
    with open(tfvars_path, "r", encoding="utf-8") as fh:
        tf = fh.read()
    problems = []
    if c.get("status") != "FROZEN":
        problems.append("the frozen config's status is not FROZEN")
    model = (c.get("model") or {}).get("modelId")
    synth, verif, region = tfvar(tf, "models.synthesisModel"), tfvar(tf, "models.verificationModel"), tfvar(tf, "region")
    for name, got in (("frozen config model.modelId", model), ("course.tfvars models.synthesisModel", synth),
                      ("course.tfvars models.verificationModel", verif)):
        if got != MODEL:
            problems.append("%s is %r, not %s" % (name, got, MODEL))
    if region != REGION:
        problems.append("course.tfvars region is %r, not %s" % (region, REGION))
    if (c.get("adjudication") or {}).get("timeoutMillis") != DERIVED_TIMEOUT_MS:
        problems.append("the frozen config's adjudication.timeoutMillis is not %d" % DERIVED_TIMEOUT_MS)
    if problems:
        raise L.SuiteError("held-out environment refused: " + "; ".join(problems))
    env = {
        "SCHOLARCHAIN_MODELS_LLM_PROVIDER": "anthropic",
        "SCHOLARCHAIN_MODELS_ANTHROPIC_MODEL_ID": model,
        "SCHOLARCHAIN_MODELS_SYNTHESIS_MODEL": synth,
        "SCHOLARCHAIN_MODELS_VERIFICATION_MODEL": verif,
        "SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS": TIMEOUT_MS,
        "SCHOLARCHAIN_MODELS_MAX_RETRIES": RETRIES,
        "SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS": "16000",
        "SCHOLARCHAIN_APPLICATION_REGION": region,
        "SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID": KEY_STORE_NAME,
        "SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER": "local",
    }
    return [(k, env[k]) for k in ALLOWLIST]


def provenance(config_path, tfvars_path, pairs):
    return {"rule": RULE, "writtenAtUtc": datetime.datetime.utcnow().strftime("%Y-%m-%dT%H:%M:%SZ"),
            "keyStoreName": KEY_STORE_NAME, "envLines": ["%s=%s" % kv for kv in pairs],
            "readFromFiles": list(READ_FROM_FILES), "constants": [k for k in ALLOWLIST if k not in READ_FROM_FILES],
            "sources": {"frozenConfig": {"path": os.path.relpath(config_path, L.REPO_ROOT), "sha256": L.sha256_file(config_path)},
                        "courseTfvars": {"path": os.path.relpath(tfvars_path, L.REPO_ROOT), "sha256": L.sha256_file(tfvars_path)}},
            "note": "non-secret values only: model IDs, limits, the region and the key-store NAME; no key and no access value"}


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--config", default=os.path.join(L.REPO_ROOT, CONFIG))
    ap.add_argument("--tfvars", default=os.path.join(L.REPO_ROOT, TFVARS))
    ap.add_argument("--provenance", action="store_true", help="print the provenance JSON instead of NAME=VALUE lines")
    a = ap.parse_args(argv)
    pairs = derive(a.config, a.tfvars)
    if a.provenance:
        print(json.dumps(provenance(a.config, a.tfvars, pairs), indent=1, sort_keys=True))
    else:
        for k, v in pairs:
            print("%s=%s" % (k, v))
    return 0


if __name__ == "__main__":
    L.run_main(main)
