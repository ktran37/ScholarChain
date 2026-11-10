import json, csv

old = {json.loads(l)['pairId'] for l in open('modules/entity-resolution/review-queue/review-queue.jsonl') if l.strip()}
new = [json.loads(l) for l in open('/private/tmp/claude-501/-Users-ktran-Documents-GitHub-ScholarChain1/03d3809f-a2ce-45ba-875a-bcd276e08c01/scratchpad/queue-v2/review-queue.jsonl') if l.strip()]
added = [o for o in new if o['pairId'] not in old]

# Hand-specified WORK decisions (pairId -> label, confidence, reason)
W = {
 'pair-af876276253d819eb3d0c1fa359127f2': ('MATCH','MEDIUM','ONE TO CHECK CLOSELY. Same three authors (Ying Liu; Lawrence T. Pileggi / Larry Pileggi; Andrzej J. Strojwas), same year 1998, same DAC venue. OpenAlex title "ftd" is a truncation of the DBLP title "ftd: An Exact Frequency to Time Domain Conversion...". Two DOI registrations of one DAC paper (ACM 10.1145/277044.277174 and IEEE 10.1109/dac.1998.724517), the same ACM/IEEE pattern as labelled row 60. Your signed OpenAlex location rule supports MATCH here: author list, year and venue corroborate. Title corroboration is weak because one side is truncated.'),
 'pair-1f6ab8bd8ac536117a4d592b3815bae0': ('NON_MATCH','MEDIUM','CONCEPTUAL CASE. Side A is the DAC 2004 proceedings VOLUME (no DOI, 0 authors); side B is one paper inside it. A container and an item in it are different works. Flagging because it is a category question, not a data question.'),
 'pair-a2d93039714a62472e3a42f4a0d21953': ('NON_MATCH','MEDIUM','CONCEPTUAL CASE, same as the other proceedings-volume row: DAC 2004 volume vs a single paper inside it (Casu and Macchiarulo). Container is not the item.'),
 'pair-60eaac81ee555b4625dc705fc976167a': ('NON_MATCH','HIGH','Two different DAC proceedings volumes, 1995 and 2010. Title overlap is only the boilerplate "Proceedings of the ... Design Automation ...". Different years, different volumes.'),
 'pair-828a166e071c83d3a03e9699803199d6': ('NON_MATCH','HIGH','Two different DAC proceedings volumes, 2004 and 2010. Boilerplate title overlap only.'),
 'pair-be46099d422cd549d14eb802c769c8f9': ('NON_MATCH','HIGH','Two different DAC proceedings volumes, 1995 and 2004. Boilerplate title overlap only.'),
 'pair-395f6088e8486102f9042d267ce8b6f2': ('NON_MATCH','HIGH','Unrelated works 27 years apart: rectangular dualisation graphs (1988, Jabri) vs verbal-deception detection (2015, Fitzpatrick et al). Shared token "Automatic" only.'),
 'pair-48e2d35839017e6a100867329477948e': ('NON_MATCH','HIGH','Unrelated: a 1997 DAC paper on symbolic timing verification vs a 2023 book "Challenges of Software Verification". Shared token "Verification" only.'),
 'pair-de6f8a784625530bf7ae19dd4802dec8': ('NON_MATCH','HIGH','Unrelated: 2023 book "Challenges of Software Verification" vs the 1997 DAC paper (OpenAlex copy). Shared token "Verification" only.'),
 'pair-cf66e5c76b95de12f14484b2c4dcaed8': ('NON_MATCH','HIGH','Two different reference works: Encyclopedia of Computational Neuroscience (2014) vs Encyclopedia of Cryptography and Security (2011). Shared token "Encyclopedia".'),
 'pair-990fe71315e16fea2868ad3c41ecd68f': ('NON_MATCH','HIGH','Two different handbooks: Genetic Programming Applications (2015) vs Medical and Healthcare Technologies (2013). Shared token "Handbook".'),
 'pair-cdde48fa19b8d938a548ccc43b6a0e56': ('NON_MATCH','HIGH','Different papers 18 years apart: latency-insensitive design (2004) vs distributed silicon compilation (2022). Shared token "approach", different authors.'),
}
WORK_DEFAULT = ('NON_MATCH','HIGH','Different DOIs, different titles, different author lists. Same venue and year only, which is what the rule selected on; DAC publishes hundreds of papers per year so a shared venue-year is not evidence of one work.')

rows=[]
for o in added:
    pid=o['pairId']; a=o['sideA']; b=o['sideB']
    if o['task']=='WORK_RESOLUTION':
        lab,conf,reason = W.get(pid, WORK_DEFAULT)
        sa='%s | %s' % (a['ref'], a['title'])
        sb='%s | %s' % (b['ref'], b['title'])
    else:
        an,bn=a['rawName'],b['rawName']
        bits=[]
        bits.append('Given names differ: "%s" vs "%s"' % (an,bn))
        sufa=[t for t in an.split() if t.isdigit()]; sufb=[t for t in bn.split() if t.isdigit()]
        if sufa and sufb: bits.append('DBLP assigns different disambiguation suffixes (%s vs %s), i.e. DBLP itself treats these as two people' % (sufa[0],sufb[0]))
        elif sufa or sufb: bits.append('one side carries a DBLP disambiguation suffix, the other does not')
        if a['orcid'] and b['orcid']: bits.append('both have ORCIDs and they differ (%s vs %s)' % (a['orcid'],b['orcid']))
        elif a['orcid'] or b['orcid']: bits.append('only one side has an ORCID, so no identifier links them')
        else: bits.append('neither side has an ORCID or OpenAlex author id')
        bits.append('different works, no shared coauthor evidence')
        lab,conf,reason='NON_MATCH','HIGH','. '.join(bits)+'. Shared surname is the only thing in common, which is what the rule selected on.'
        sa='%s | %s' % (a['ref'], an); sb='%s | %s' % (b['ref'], bn)
    rows.append({'pairId':pid,'task':o['task'],'sideA':sa,'sideB':sb,
                 'suggested_label':lab,'confidence':conf,'reasoning':reason,
                 'your_label':'','your_notes':''})

rows.sort(key=lambda r:(r['task'], r['pairId']))
with open('docs/agent-runs/phase-05/drafts/human-actions/PREPARED-suggestions-rule2-negatives-2026-11-10.csv','w',newline='') as f:
    w=csv.DictWriter(f, fieldnames=['n','pairId','task','sideA','sideB','suggested_label','confidence','reasoning','your_label','your_notes'])
    w.writeheader()
    for i,r in enumerate(rows,1):
        r2={'n':i}; r2.update(r); w.writerow(r2)
import collections
print('rows:',len(rows))
print('suggested:',dict(collections.Counter(r['suggested_label'] for r in rows)))
print('by task+label:',dict(collections.Counter((r['task'],r['suggested_label']) for r in rows)))
print('confidence:',dict(collections.Counter(r['confidence'] for r in rows)))
