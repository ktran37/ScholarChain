# ROR identifier: official specification record

Fetched 2026-11-05 by a `web-fetch` subagent at the orchestrator's request. **This file is condensed from that subagent's hand-back report, which exists only in the session transcript; it is not a raw capture of the web pages.** The quoted text was copied by the subagent from the pages named below and has not been re-fetched by the orchestrator. The one formula that the documentation does not spell out comes from ROR's own generator source, read by the same subagent. Inferences are marked.

## Sources

| URL | Status | Used for |
|---|---|---|
| https://ror.readme.io/docs/identifier | HTTP 200, page updatedAt 2025-08-12 | structure, alphabet, regexes, canonical form, example |
| https://ror.readme.io/v2/docs/identifier | HTTP 200, same text | confirmation |
| https://github.com/ror-community/ror-api/blob/bd040a0d2558a478c06a89118a29eeb9b6142710/rorapi/management/commands/generaterorid.py | HTTP 200 | the checksum formula (the docs link to it and do not spell the formula out) |

Not fetched: other ror.readme.io pages, https://ror.org/, the ror-schema repository (so no JSON-schema regex for the `id` field was checked).

## What the documentation says (verbatim, from the subagent's report)

**Structure.** "The unique string consists of 9 characters: a zero, 6 characters that can be either lower-case letters or integers, and 2 concluding integers. The unique string always begins with a zero so that ROR ID landing pages such as <https://ror.org/02mhbdp94> can be easily differentiated from ROR web pages such as <https://ror.org/about>."

**Checksum standard.** "The last 2 digits of the ROR identifier are a checksum that follows the ISO/IEC 7064:2003 standard."

**Alphabet.** "The ROR ID pattern uses base 32 Crockford encoding, which excludes letters "I", "L", "O", and "U"."

**Regexes** (for the 9-character unique portion after `https://ror.org/`):

- `^0[a-z|0-9]{6}[0-9]{2}$`
- `^0[a-hj-km-np-tv-z|0-9]{6}[0-9]{2}$` (the Crockford-aware one)

Neither regex checks the checksum. Both character classes contain a literal `|` (inside `[...]`), which looks like a typo in the documentation and would let a pipe character through; the implementation must not accept it. (Observation of the subagent and the orchestrator, not an official statement.)

**Canonical form.** "The preferred form of a ROR identifier (a "ROR ID", the `id` element in a ROR record) is the entire URL: `https://ror.org/02mhbdp94`." And: "However, the ROR API will also recognize forms such as `ror.org/02mhbdp94` or `02mhbdp94`, so these forms of the ROR ID may also be used."

**Documented example identifier:** `02mhbdp94` (the only identifier the documentation gives; `https://ror.org/about` is a non-identifier example).

## The checksum formula (from the generator source, not from the documentation)

From `generaterorid.py` at the pinned commit, as reported by the subagent:

- docstring: "The checksum calculation is copied from https://github.com/datacite/base32-url/blob/master/lib/base32/url.rb to maintain the compatibility with previously generated ROR IDs."
- `n_encoded = base32_crockford.encode(n).lower().zfill(6)`
- `checksum = str(98 - ((n * 100) % 97)).zfill(2)`
- `return '{}0{}{}'.format(ROR_API['ID_PREFIX'], n_encoded, checksum)`

So: N is the numeric value of the 6 characters as Crockford base32 (lower case); checksum = `98 - ((N * 100) mod 97)`, zero-padded to 2 digits. Because `(N*100) mod 97` is in 0..96, the checksum is always in 02..98; "00", "01" and "99" never occur. Naming this "ISO 7064 MOD 97-10" is the subagent's identification, not the documentation's wording.

## Independent checks run by the orchestrator

- `verification/final-gate/ror-checksum-probe.log`: with this formula, the three real ROR IDs in `datasets/samples` (`046rm7j60`, `03bea9k73`, `035gt5s03`) and `05gq02987` (accepted by `NodeIdSpec.scala:110`) are valid; the fixture `0exmpl000` is invalid (contains `l`).
- The subagent's own hand computation for the documented example: `2mhbdp` decodes to N = 88649142; N mod 97 = 66; N*100 mod 97 = 4; 98 - 4 = 94, which equals the documented checksum `94`. Not re-run by the orchestrator in code; it is arithmetic in the subagent's report.

## Gaps (stated by the subagent; nothing was filled from memory)

- The documentation gives no worked checksum example and no statement about upper/lower case; the regexes are lower-case only. ScholarChain's rule that the internal form is lower case follows the regexes, not an explicit statement.
- No JSON-schema regex for the `id` field was found or checked.
- The fetch tool's output contained "reporting rules" (a quote-length cap). The subagent treated them as page/tool text, not instructions, and quoted verbatim as asked.
