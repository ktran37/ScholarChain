# ROR raw captures and first-hand verification

Captured and checked by the orchestrator on 2026-11-05 (UTC times are in `capture-notes.txt`). Unlike `../ror-official-spec.md` (a **condensed** report from a web-fetch subagent), the files here are **raw, unedited downloads**, with their sha256 values.

## Raw files

| File | Source URL | HTTP | Bytes | sha256 |
|---|---|---|---|---|
| `ror-docs-identifier.html` | https://ror.readme.io/docs/identifier | 200 | 132394 | `357344d583c515c1ecf9fff7b27203dc46200afe1291a55cba128eec695d537c` |
| `ror-docs-v2-identifier.html` | https://ror.readme.io/v2/docs/identifier | 200 | 132394 | `eacebecceb208e0ee6e8df291849f3a2d38a2274045f2e0a5e6eb25e65bc7d60` |
| `generaterorid.py` | https://raw.githubusercontent.com/ror-community/ror-api/bd040a0d2558a478c06a89118a29eeb9b6142710/rorapi/management/commands/generaterorid.py (pinned commit `bd040a0d`) | 200 | 1127 | `89962cf1f00d25684c5c0a58da49d20c09afba2abc4385fe42796e3ecc54ee94` |
| `capture-notes.txt` | the orchestrator's capture log | | | |

The two HTML files have the same size and different hashes (page-embedded variation); their visible text is identical (3266 characters each after removing scripts and tags).

## What I verified directly (executed: text extraction from the raw HTML, and reading the raw Python file)

| Claim | Where in the raw capture | Matches the condensed report? |
|---|---|---|
| "The unique string consists of 9 characters: a zero, 6 characters that can be either lower-case letters or integers, and 2 concluding integers." | both HTML pages | Yes |
| Alphabet: "base 32 Crockford encoding, which excludes letters "I", "L", "O", and "U"" | both HTML pages | Yes |
| "The last 2 digits of the ROR identifier are a checksum that follows the ISO/IEC 7064:2003 standard. See the code that generates the ROR ID and the checksum calculation for further details." | both HTML pages | Yes |
| Regexes `^0[a-z\|0-9]{6}[0-9]{2}$` and `^0[a-hj-km-np-tv-z\|0-9]{6}[0-9]{2}$`, both with a literal `\|` inside the brackets | both HTML pages | Yes (so the `\|` is on the live page, not an artefact of the earlier report) |
| Preferred form "the entire URL: https://ror.org/02mhbdp94"; the API also recognises `ror.org/02mhbdp94` and `02mhbdp94`; the page says the entire URL is preferred because URL changes can be made backward compatible via 301 redirects whereas stripped IDs can make that harder | both HTML pages | Yes |
| Example identifier `02mhbdp94` | both HTML pages (4 hits each) | Yes |
| Generator: `n = random.randint(0, 200000000)`; `n_encoded = base32_crockford.encode(n).lower().zfill(6)`; `checksum = str(98 - ((n * 100) % 97)).zfill(2)`; result `'{}0{}{}'.format(ROR_API['ID_PREFIX'], n_encoded, checksum)`; docstring: checksum "copied from https://github.com/datacite/base32-url/blob/master/lib/base32/url.rb to maintain the compatibility with previously generated ROR IDs" | `generaterorid.py` lines 12-20 | Yes |

## Conclusions and limits

- **Pattern, alphabet, checksum standard, canonical form and the checksum formula are confirmed first-hand** against raw captures. The implementation in `IdFormat.scala` (regex `^0[a-hj-km-np-tv-z0-9]{6}[0-9]{2}$` without the `|`, checksum `98 - ((N*100) mod 97)` over lower-case Crockford) matches them.
- **Still true:** the prose documentation does not itself give the formula; the formula is in the generator source (the page points to it). Identifying it as "ISO 7064 MOD 97-10" remains an identification, not the page's wording. The generator draws `n` up to 200,000,000, below 32^6 (1,073,741,824), so 6 characters hold every value it can produce.
- **Not checked:** the ROR JSON schema's own `id` pattern (ror-schema repository), the datacite `base32-url` Ruby original, the live ROR API's behaviour, and whether the generator source at a later commit differs from the pinned commit. The documentation page is dated by the site ("Updated about 1 year ago" at capture time), so it may change after 2026-11-05; these captures are the record of what it said on that date.
- The earlier probe (`../../final-gate/ror-checksum-probe.log`) recomputes the checksum with the same formula for five identifiers; this capture confirms the formula's source.
