"""Read-only loaders for the local 10k Spark output of P16-WO-P0 and the pinned DBLP extract
(owner: experiment-engineer; P16-WO-01). Standard library only.

The graph is read from the loader-ready text outputs that the Spark run wrote and that Phase 15
loaded into Neptune and DynamoDB: `neptune/<label>/part-*.csv` (openCypher CSV,
neptune-opencypher-csv-v1) and `jsonl/<table>/part-*.jsonl`. Parquet tables are not read (no
standard-library reader); the run's `_table-digests.json` ties both forms to one record set.
Every file is verified against the P0 SHA256SUMS before it is read (p16lib.Inputs.p0_file).
"""

import csv
import html
import json
import re

csv.field_size_limit(1 << 26)

NODE_LABELS = ("Researcher", "Work", "Venue", "Topic", "Institution")
EDGE_LABELS = {
    "AUTHORED": ("Researcher", "Work"),
    "COAUTHORED_WITH": ("Researcher", "Researcher"),
    "PUBLISHED_IN": ("Work", "Venue"),
    "HAS_TOPIC": ("Work", "Topic"),
    "AFFILIATED_WITH": ("Researcher", "Institution"),
}


def _rows(inp, run_rel, sub, suffix):
    files = inp.p0_glob(run_rel + "/" + sub + "/", suffix)
    files = [f for f in files if f.rsplit("/", 1)[-1].startswith("part-")]
    if not files:
        raise ValueError("no part files under %s/%s" % (run_rel, sub))
    return files


class Graph:
    def __init__(self, inp, run_rel):
        self.files = {}
        self.nodes = {}
        self.node_rows = {}
        self.node_dupes = {}
        for label in NODE_LABELS:
            ids, rows, dup = set(), {}, 0
            for rel in _rows(inp, run_rel, "neptune/" + label, ".csv"):
                self.files.setdefault("neptune/" + label, []).append(rel)
                with open(inp.p0_file(rel), "r", encoding="utf-8", newline="") as fh:
                    for r in csv.DictReader(fh):
                        i = r[":ID"]
                        if i in ids:
                            dup += 1
                        ids.add(i)
                        rows[i] = r
            self.nodes[label], self.node_rows[label], self.node_dupes[label] = ids, rows, dup
        self.edges = {}
        self.edge_dupes = {}
        for label in EDGE_LABELS:
            rows, seen, dup = [], set(), 0
            for rel in _rows(inp, run_rel, "neptune/" + label, ".csv"):
                self.files.setdefault("neptune/" + label, []).append(rel)
                with open(inp.p0_file(rel), "r", encoding="utf-8", newline="") as fh:
                    for r in csv.DictReader(fh):
                        if r[":ID"] in seen:
                            dup += 1
                        seen.add(r[":ID"])
                        rows.append(r)
            self.edges[label], self.edge_dupes[label] = rows, dup
        self.edge_support = []
        for rel in _rows(inp, run_rel, "jsonl/edge-support", ".jsonl"):
            self.files.setdefault("jsonl/edge-support", []).append(rel)
            with open(inp.p0_file(rel), "r", encoding="utf-8") as fh:
                for line in fh:
                    if line.strip():
                        self.edge_support.append(json.loads(line))
        self.metrics = {}
        for rel in _rows(inp, run_rel, "jsonl/researcher-metrics", ".jsonl"):
            self.files.setdefault("jsonl/researcher-metrics", []).append(rel)
            with open(inp.p0_file(rel), "r", encoding="utf-8") as fh:
                for line in fh:
                    if line.strip():
                        r = json.loads(line)
                        self.metrics[(r.get("researcherId"), "%s-%s" % (r.get("windowStartYear"), r.get("windowEndYear")))] = r
        self.semantic_ids = set()
        for rel in _rows(inp, run_rel, "jsonl/semantic-summaries", ".jsonl"):
            self.files.setdefault("jsonl/semantic-summaries", []).append(rel)
            with open(inp.p0_file(rel), "r", encoding="utf-8") as fh:
                for line in fh:
                    if line.strip():
                        self.semantic_ids.add(json.loads(line).get("summaryId"))
        self.authored_by = {}   # researcher -> set(work)
        self.authors_of = {}    # work -> set(researcher)
        for r in self.edges["AUTHORED"]:
            self.authored_by.setdefault(r[":START_ID"], set()).add(r[":END_ID"])
            self.authors_of.setdefault(r[":END_ID"], set()).add(r[":START_ID"])
        self.coedge = {}
        for r in self.edges["COAUTHORED_WITH"]:
            self.coedge[r[":ID"]] = r
        self.support_by_edge = {}
        for s in self.edge_support:
            self.support_by_edge.setdefault(s["edgeId"], []).append(s)

    def window_label(self, r):
        return r.get("windowLabel:String") or "%s-%s" % (r.get("windowStartYear:Int"), r.get("windowEndYear:Int"))

    def dblp_key_of_work(self, work_id):
        r = self.node_rows["Work"].get(work_id)
        if r is not None and r.get("source:String") == "dblp" and r.get("sourceRecordId:String"):
            return r["sourceRecordId:String"]
        if work_id.startswith("dblp:"):
            return work_id[len("dblp:"):]
        return None


RECORD_RE = re.compile(
    r'<(article|inproceedings|proceedings|book|incollection|phdthesis|mastersthesis|www|data)\s[^>]*?key="([^"]+)"[^>]*>(.*?)</\1>',
    re.S)
AUTHOR_RE = re.compile(r"<author[^>]*>(.*?)</author>", re.S)
YEAR_RE = re.compile(r"<year>(\d{4})</year>")
TITLE_RE = re.compile(r"<title[^>]*>(.*?)</title>", re.S)
TAG_RE = re.compile(r"<[^>]+>")


def load_dblp(path, wanted_keys=None):
    """{key: {"authors": [...], "year": int|None, "title": str}} for the records of the pinned
    extract (ISO-8859-1 with HTML-named entities). wanted_keys limits what is kept."""
    with open(path, "r", encoding="latin-1") as fh:
        data = fh.read()
    out = {}
    for m in RECORD_RE.finditer(data):
        key = m.group(2)
        if wanted_keys is not None and key not in wanted_keys:
            continue
        body = m.group(3)
        authors = [html.unescape(TAG_RE.sub("", a)).strip() for a in AUTHOR_RE.findall(body)]
        y = YEAR_RE.search(body)
        t = TITLE_RE.search(body)
        out[key] = {"authors": authors, "year": int(y.group(1)) if y else None,
                    "title": html.unescape(TAG_RE.sub("", t.group(1))).strip() if t else None}
    return out


def strip_dblp_suffix(name):
    """DBLP homonym suffix ' 0001' removed for display-name comparison."""
    return re.sub(r"\s+\d{4}$", "", (name or "").strip())
