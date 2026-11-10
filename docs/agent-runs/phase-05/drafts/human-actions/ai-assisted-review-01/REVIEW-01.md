# Review 01: The first 20 pairs in the original batch

> In chat, the reviewer accepted the proposed labels for the remaining 170 pairs and confirmed checking the sources for each pair. The decisions are recorded below.

This worksheet preserves the initial AI suggestions alongside the reviewer’s decisions. The original frozen batch supplies the pair order. The evidence excerpts come from the archived source records. Later evidence supplied by the reviewer appears with the relevant decision. Pair 129 is also included because it concerns the same panel as pairs 9 and 17.

## Pair list

| # | Pair | AI suggestion |
|---|---|---|
| 1 | `pair-e46283706cf245964c3c590b3ee043ae` | MATCH |
| 2 | `pair-8aa5bf75ebe007fa1a6be0c2f228057e` | MATCH |
| 3 | `pair-62c0f8674a387cf4cd3d167815496ec9` | MATCH |
| 4 | `pair-eeaf9fec9fbbbff281844f6776dd0279` | MATCH |
| 5 | `pair-c56cb52325b5e95fefdc1686de70c920` | MATCH |
| 6 | `pair-7a49f759fc508b5ba2817341bafe2ec4` | UNSURE |
| 7 | `pair-b6c0ea71577617e33c55dd8efd301e04` | MATCH |
| 8 | `pair-89aa1413ba4ac44d74c70a174c39b295` | MATCH |
| 9 | `pair-b96403e4b96cd508aaccb191caac6543` | NON_MATCH |
| 10 | `pair-f71392c132d991539c64a6a1096ce959` | MATCH |
| 11 | `pair-8578c9ffd7ce2aeaa7417a294767ae7c` | MATCH |
| 12 | `pair-ba96e21e1bb801236bb64495672bd45c` | MATCH |
| 13 | `pair-db10ed23e9d453880d96e45d6a421885` | UNSURE |
| 14 | `pair-e18d9c0c2f6348baf80487a8c34b3144` | MATCH |
| 15 | `pair-119a3caf37bb6d802bdf625b8c325b87` | MATCH |
| 16 | `pair-3ed7ea225d7bdf89df2f46108f3f8d88` | MATCH |
| 17 | `pair-b20d5e6828c90e207315e167111ed741` | NON_MATCH |
| 18 | `pair-e9dc86a0323b3de721befbc7edd58a2a` | MATCH |
| 19 | `pair-2e02f1798ec979efac91782e17d3b2e5` | MATCH |
| 20 | `pair-0de1830df91a77d9fd2d43aa7474bdee` | MATCH |

## 01. pair-e46283706cf245964c3c590b3ee043ae

Task: `RESEARCHER_IDENTITY`. **AI suggestion: MATCH.**

Rationale: The full and abbreviated names are consistent. The title, year and five-author roster agree. The DOIs differ and the author moves from position 5 to 4.

Review check: Check whether the two DOIs describe the same paper.

### Source A — DBLP

**Alberto L. Sangiovanni-Vincentelli**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/dblp/dblp-2026-11-01-sample.xml:646) — `DBLP:conf/dac/KhatriMBOS99#5`, line 646.

Work: A Novel VLSI Layout Fabric for Deep Sub-Micron Applications. (1999). Author position 5.

```xml
<inproceedings mdate="2018-11-06" key="conf/dac/KhatriMBOS99">
<author>Sunil P. Khatri</author>
<author>Amit Mehrotra</author>
<author>Robert K. Brayton</author>
<author>Ralph H. J. M. Otten</author>
<author>Alberto L. Sangiovanni-Vincentelli</author>
<title>A Novel VLSI Layout Fabric for Deep Sub-Micron Applications.</title>
<pages>491-496</pages>
<year>1999</year>
<crossref>conf/dac/1999</crossref>
<booktitle>DAC</booktitle>
<ee>https://doi.org/10.1145/309847.309985</ee>
<url>db/conf/dac/dac99.html#KhatriMBOS99</url>
</inproceedings>
```

### Source B — OPENALEX

**A. Sangiovanni-Vincentelli**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/openalex/openalex-works-sample.jsonl:24) — `OPENALEX:W2049389210#4`, line 24.

Work: A novel VLSI layout fabric for deep sub-micron applications (1999). Author position 4.

```json
{
  "id": "https://openalex.org/W2049389210",
  "doi": "https://doi.org/10.1109/dac.1999.781365",
  "title": "A novel VLSI layout fabric for deep sub-micron applications",
  "publication_year": 1999,
  "biblio": {
    "first_page": "491",
    "issue": null,
    "last_page": "496",
    "volume": null
  },
  "authorships": [
    {
      "affiliations": [],
      "author": {
        "display_name": "Sunil P. Khatri",
        "id": "https://openalex.org/A5021685706",
        "observed_orcids": [
          "https://orcid.org/0000-0001-7134-9929"
        ],
        "orcid": "https://orcid.org/0000-0001-7134-9929"
      },
      "author_position": "first",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [],
      "raw_author_name": "S.P. Khatri",
      "raw_orcid": null
    },
    {
      "affiliations": [],
      "author": {
        "display_name": "Amit P. Mehrotra",
        "id": "https://openalex.org/A5110736159",
        "observed_orcids": [
          "https://orcid.org/0009-0008-6758-3294"
        ],
        "orcid": "https://orcid.org/0009-0008-6758-3294"
      },
      "author_position": "middle",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [],
      "raw_author_name": "A. Mehrotra",
      "raw_orcid": null
    },
    {
      "affiliations": [],
      "author": {
        "display_name": "Robert K. Brayton",
        "id": "https://openalex.org/A5064568178",
        "observed_orcids": [
          "https://orcid.org/0000-0002-3861-1718"
        ],
        "orcid": "https://orcid.org/0000-0002-3861-1718"
      },
      "author_position": "middle",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [],
      "raw_author_name": "R.K. Brayton",
      "raw_orcid": null
    },
    {
      "affiliations": [],
      "author": {
        "display_name": "A. Sangiovanni-Vincentelli",
        "id": "https://openalex.org/A5160456309",
        "observed_orcids": [],
        "orcid": null
      },
      "author_position": "middle",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [],
      "raw_author_name": "A. Sangiovanni-Vincentelli",
      "raw_orcid": null
    },
    {
      "affiliations": [],
      "author": {
        "display_name": "R.H.J.M. Otten",
        "id": "https://openalex.org/A5160536768",
        "observed_orcids": [],
        "orcid": null
      },
      "author_position": "last",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [],
      "raw_author_name": "R.H.J.M. Otten",
      "raw_orcid": null
    }
  ]
}
```

**Reviewer decision (confirmed in chat): MATCH.**


## 02. pair-8aa5bf75ebe007fa1a6be0c2f228057e

Task: `RESEARCHER_IDENTITY`. **AI suggestion: MATCH.**

Rationale: Amit Mehrotra and Amit P. Mehrotra appear in position 2 with corresponding titles and coauthors. The DOIs differ.

Review check: Check the relationship between the two records. Only OpenAlex supplies an ORCID.

### Source A — DBLP

**Amit Mehrotra**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/dblp/dblp-2026-11-01-sample.xml:646) — `DBLP:conf/dac/KhatriMBOS99#2`, line 646.

Work: A Novel VLSI Layout Fabric for Deep Sub-Micron Applications. (1999). Author position 2.

```xml
<inproceedings mdate="2018-11-06" key="conf/dac/KhatriMBOS99">
<author>Sunil P. Khatri</author>
<author>Amit Mehrotra</author>
<author>Robert K. Brayton</author>
<author>Ralph H. J. M. Otten</author>
<author>Alberto L. Sangiovanni-Vincentelli</author>
<title>A Novel VLSI Layout Fabric for Deep Sub-Micron Applications.</title>
<pages>491-496</pages>
<year>1999</year>
<crossref>conf/dac/1999</crossref>
<booktitle>DAC</booktitle>
<ee>https://doi.org/10.1145/309847.309985</ee>
<url>db/conf/dac/dac99.html#KhatriMBOS99</url>
</inproceedings>
```

### Source B — OPENALEX

**Amit P. Mehrotra**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/openalex/openalex-works-sample.jsonl:24) — `OPENALEX:W2049389210#2`, line 24.

Work: A novel VLSI layout fabric for deep sub-micron applications (1999). Author position 2.

```json
{
  "id": "https://openalex.org/W2049389210",
  "doi": "https://doi.org/10.1109/dac.1999.781365",
  "title": "A novel VLSI layout fabric for deep sub-micron applications",
  "publication_year": 1999,
  "biblio": {
    "first_page": "491",
    "issue": null,
    "last_page": "496",
    "volume": null
  },
  "authorships": [
    {
      "affiliations": [],
      "author": {
        "display_name": "Sunil P. Khatri",
        "id": "https://openalex.org/A5021685706",
        "observed_orcids": [
          "https://orcid.org/0000-0001-7134-9929"
        ],
        "orcid": "https://orcid.org/0000-0001-7134-9929"
      },
      "author_position": "first",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [],
      "raw_author_name": "S.P. Khatri",
      "raw_orcid": null
    },
    {
      "affiliations": [],
      "author": {
        "display_name": "Amit P. Mehrotra",
        "id": "https://openalex.org/A5110736159",
        "observed_orcids": [
          "https://orcid.org/0009-0008-6758-3294"
        ],
        "orcid": "https://orcid.org/0009-0008-6758-3294"
      },
      "author_position": "middle",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [],
      "raw_author_name": "A. Mehrotra",
      "raw_orcid": null
    },
    {
      "affiliations": [],
      "author": {
        "display_name": "Robert K. Brayton",
        "id": "https://openalex.org/A5064568178",
        "observed_orcids": [
          "https://orcid.org/0000-0002-3861-1718"
        ],
        "orcid": "https://orcid.org/0000-0002-3861-1718"
      },
      "author_position": "middle",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [],
      "raw_author_name": "R.K. Brayton",
      "raw_orcid": null
    },
    {
      "affiliations": [],
      "author": {
        "display_name": "A. Sangiovanni-Vincentelli",
        "id": "https://openalex.org/A5160456309",
        "observed_orcids": [],
        "orcid": null
      },
      "author_position": "middle",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [],
      "raw_author_name": "A. Sangiovanni-Vincentelli",
      "raw_orcid": null
    },
    {
      "affiliations": [],
      "author": {
        "display_name": "R.H.J.M. Otten",
        "id": "https://openalex.org/A5160536768",
        "observed_orcids": [],
        "orcid": null
      },
      "author_position": "last",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [],
      "raw_author_name": "R.H.J.M. Otten",
      "raw_orcid": null
    }
  ]
}
```

**Reviewer decision (confirmed in chat): MATCH.**


## 03. pair-62c0f8674a387cf4cd3d167815496ec9

Task: `RESEARCHER_IDENTITY`. **AI suggestion: MATCH.**

Rationale: The DOI, third author position, name and coauthors agree. DBLP adds the disambiguation suffix 0015.

Review check: Check the author entry. Only one source supplies an ORCID.

### Source A — DBLP

**Zihao Liu 0015**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/dblp/dblp-2026-11-01-sample.xml:683) — `DBLP:conf/dac/LiuLLWY20#3`, line 683.

Work: Monitoring the Health of Emerging Neural Network Accelerators with Cost-effective Concurrent Test. (2020). Author position 3.

```xml
<inproceedings mdate="2026-05-06" key="conf/dac/LiuLLWY20">
<author>Qi Liu 0017</author>
<author>Tao Liu 0023</author>
<author>Zihao Liu 0015</author>
<author orcid="0000-0003-3440-1905">Wujie Wen</author>
<author>Chengmo Yang</author>
<title>Monitoring the Health of Emerging Neural Network Accelerators with Cost-effective Concurrent Test.</title>
<pages>1-6</pages>
<year>2020</year>
<booktitle>DAC</booktitle>
<ee>https://doi.org/10.1109/DAC18072.2020.9218675</ee>
<crossref>conf/dac/2020</crossref>
<url>db/conf/dac/dac2020.html#LiuLLWY20</url>
</inproceedings>
```

### Source B — OPENALEX

**Zihao Liu**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/openalex/openalex-works-sample.jsonl:27) — `OPENALEX:W3091984031#3`, line 27.

Work: Monitoring the Health of Emerging Neural Network Accelerators with Cost-effective Concurrent Test (2020). Author position 3.

```json
{
  "id": "https://openalex.org/W3091984031",
  "doi": "https://doi.org/10.1109/dac18072.2020.9218675",
  "title": "Monitoring the Health of Emerging Neural Network Accelerators with Cost-effective Concurrent Test",
  "publication_year": 2020,
  "biblio": {
    "first_page": "1",
    "issue": null,
    "last_page": "6",
    "volume": null
  },
  "authorships": [
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I186143895"
          ],
          "raw_affiliation_string": "Lehigh University"
        }
      ],
      "author": {
        "display_name": "Qi Liu",
        "id": "https://openalex.org/A5100453144",
        "observed_orcids": [
          "https://orcid.org/0000-0001-5378-6404",
          "https://orcid.org/0000-0001-6956-5550",
          "https://orcid.org/0000-0003-0912-0327"
        ],
        "orcid": "https://orcid.org/0000-0001-5378-6404"
      },
      "author_position": "first",
      "countries": [
        "US"
      ],
      "institutions": [
        {
          "country_code": "US",
          "display_name": "Lehigh University",
          "id": "https://openalex.org/I186143895",
          "lineage": [
            "https://openalex.org/I186143895"
          ],
          "ror": "https://ror.org/012afjb06",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "Lehigh University"
      ],
      "raw_author_name": "Qi Liu",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I19700959"
          ],
          "raw_affiliation_string": "Florida International University"
        }
      ],
      "author": {
        "display_name": "Tao Liu",
        "id": "https://openalex.org/A5018158652",
        "observed_orcids": [
          "https://orcid.org/0000-0002-0096-2096"
        ],
        "orcid": "https://orcid.org/0000-0002-0096-2096"
      },
      "author_position": "middle",
      "countries": [
        "US"
      ],
      "institutions": [
        {
          "country_code": "US",
          "display_name": "Florida International University",
          "id": "https://openalex.org/I19700959",
          "lineage": [
            "https://openalex.org/I19700959"
          ],
          "ror": "https://ror.org/02gz6gg07",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "Florida International University"
      ],
      "raw_author_name": "Tao Liu",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I19700959"
          ],
          "raw_affiliation_string": "Florida International University"
        }
      ],
      "author": {
        "display_name": "Zihao Liu",
        "id": "https://openalex.org/A5100323067",
        "observed_orcids": [
          "https://orcid.org/0000-0002-5627-3759",
          "https://orcid.org/0009-0004-5270-3258",
          "https://orcid.org/0009-0008-8246-9553",
          "https://orcid.org/0009-0009-7749-5738",
          "https://orcid.org/0000-0001-5306-6626"
        ],
        "orcid": "https://orcid.org/0000-0002-5627-3759"
      },
      "author_position": "middle",
      "countries": [
        "US"
      ],
      "institutions": [
        {
          "country_code": "US",
          "display_name": "Florida International University",
          "id": "https://openalex.org/I19700959",
          "lineage": [
            "https://openalex.org/I19700959"
          ],
          "ror": "https://ror.org/02gz6gg07",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "Florida International University"
      ],
      "raw_author_name": "Zihao Liu",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I186143895"
          ],
          "raw_affiliation_string": "Lehigh University"
        }
      ],
      "author": {
        "display_name": "Wujie Wen",
        "id": "https://openalex.org/A5103129518",
        "observed_orcids": [
          "https://orcid.org/0000-0003-3440-1905",
          "https://orcid.org/0000-0003-0011-0675"
        ],
        "orcid": "https://orcid.org/0000-0003-3440-1905"
      },
      "author_position": "middle",
      "countries": [
        "US"
      ],
      "institutions": [
        {
          "country_code": "US",
          "display_name": "Lehigh University",
          "id": "https://openalex.org/I186143895",
          "lineage": [
            "https://openalex.org/I186143895"
          ],
          "ror": "https://ror.org/012afjb06",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "Lehigh University"
      ],
      "raw_author_name": "Wujie Wen",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I86501945"
          ],
          "raw_affiliation_string": "University of Delaware"
        }
      ],
      "author": {
        "display_name": "Chengmo Yang",
        "id": "https://openalex.org/A5016268650",
        "observed_orcids": [
          "https://orcid.org/0000-0003-0978-1504"
        ],
        "orcid": "https://orcid.org/0000-0003-0978-1504"
      },
      "author_position": "last",
      "countries": [
        "US"
      ],
      "institutions": [
        {
          "country_code": "US",
          "display_name": "University of Delaware",
          "id": "https://openalex.org/I86501945",
          "lineage": [
            "https://openalex.org/I86501945"
          ],
          "ror": "https://ror.org/01sbq1a82",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "University of Delaware"
      ],
      "raw_author_name": "Chengmo Yang",
      "raw_orcid": null
    }
  ]
}
```

**Reviewer decision (confirmed in chat): MATCH.**


## 04. pair-eeaf9fec9fbbbff281844f6776dd0279

Task: `RESEARCHER_IDENTITY`. **AI suggestion: MATCH.**

Rationale: The DOI, second author position, coauthor Hsuan Hsiao and University of Toronto affiliation agree. The names are consistent.

Review check: Check the middle-name variant.

### Source A — CROSSREF

**Jason Anderson**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/crossref/crossref-works-sample.jsonl:21) — `CROSSREF:10.1145/3316781.3317924#2`, line 21.

Work: Thread Weaving (2019). Author position 2.

```json
{
  "DOI": "10.1145/3316781.3317924",
  "title": [
    "Thread Weaving"
  ],
  "published": {
    "date-parts": [
      [
        2019,
        6,
        2
      ]
    ]
  },
  "page": "1-6",
  "author": [
    {
      "affiliation": [
        {
          "name": "University of Toronto"
        }
      ],
      "family": "Hsiao",
      "given": "Hsuan",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "first"
    },
    {
      "affiliation": [
        {
          "name": "University of Toronto"
        }
      ],
      "family": "Anderson",
      "given": "Jason",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    }
  ],
  "chair": null,
  "relation": {},
  "update-to": null,
  "updated-by": null
}
```

### Source B — OPENALEX

**Jason Helge Anderson**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/openalex/openalex-works-sample.jsonl:21) — `OPENALEX:W2945329411#2`, line 21.

Work: Thread Weaving (2019). Author position 2.

```json
{
  "id": "https://openalex.org/W2945329411",
  "doi": "https://doi.org/10.1145/3316781.3317924",
  "title": "Thread Weaving",
  "publication_year": 2019,
  "biblio": {
    "first_page": "1",
    "issue": null,
    "last_page": "6",
    "volume": null
  },
  "authorships": [
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I185261750"
          ],
          "raw_affiliation_string": "University of Toronto"
        }
      ],
      "author": {
        "display_name": "Hsuan Hsiao",
        "id": "https://openalex.org/A5054610735",
        "observed_orcids": [],
        "orcid": null
      },
      "author_position": "first",
      "countries": [
        "CA"
      ],
      "institutions": [
        {
          "country_code": "CA",
          "display_name": "University of Toronto",
          "id": "https://openalex.org/I185261750",
          "lineage": [
            "https://openalex.org/I185261750"
          ],
          "ror": "https://ror.org/03dbr7087",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "University of Toronto"
      ],
      "raw_author_name": "Hsuan Hsiao",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I185261750"
          ],
          "raw_affiliation_string": "University of Toronto"
        }
      ],
      "author": {
        "display_name": "Jason Helge Anderson",
        "id": "https://openalex.org/A5102812429",
        "observed_orcids": [
          "https://orcid.org/0000-0001-9083-6853"
        ],
        "orcid": "https://orcid.org/0000-0001-9083-6853"
      },
      "author_position": "last",
      "countries": [
        "CA"
      ],
      "institutions": [
        {
          "country_code": "CA",
          "display_name": "University of Toronto",
          "id": "https://openalex.org/I185261750",
          "lineage": [
            "https://openalex.org/I185261750"
          ],
          "ror": "https://ror.org/03dbr7087",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "University of Toronto"
      ],
      "raw_author_name": "Jason Anderson",
      "raw_orcid": null
    }
  ]
}
```

**Reviewer decision (confirmed in chat): MATCH.**


## 05. pair-c56cb52325b5e95fefdc1686de70c920

Task: `RESEARCHER_IDENTITY`. **AI suggestion: MATCH.**

Rationale: Both sources report Peter Deaville at position 2 with the same ORCID, DOI and coauthors.

Review check: Check the ORCID and position in both records.

### Source A — DBLP

**Peter Deaville**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/dblp/dblp-2026-11-01-sample.xml:574) — `DBLP:conf/dac/ZhangDV22#2`, line 574.

Work: Statistical computing framework and demonstration for in-memory computing systems. (2022). Author position 2.

```xml
<inproceedings mdate="2025-03-03" key="conf/dac/ZhangDV22">
<author>Bonan Zhang</author>
<author orcid="0000-0001-8029-1060">Peter Deaville</author>
<author>Naveen Verma</author>
<title>Statistical computing framework and demonstration for in-memory computing systems.</title>
<pages>979-984</pages>
<year>2022</year>
<booktitle>DAC</booktitle>
<ee>https://doi.org/10.1145/3489517.3530557</ee>
<ee>https://www.wikidata.org/entity/Q130970879</ee>
<crossref>conf/dac/2022</crossref>
<url>db/conf/dac/dac2022.html#ZhangDV22</url>
</inproceedings>
```

### Source B — OPENALEX

**Peter Deaville**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/openalex/openalex-works-sample.jsonl:18) — `OPENALEX:W4293022965#2`, line 18.

Work: Statistical computing framework and demonstration for in-memory computing systems (2022). Author position 2.

```json
{
  "id": "https://openalex.org/W4293022965",
  "doi": "https://doi.org/10.1145/3489517.3530557",
  "title": "Statistical computing framework and demonstration for in-memory computing systems",
  "publication_year": 2022,
  "biblio": {
    "first_page": "979",
    "issue": null,
    "last_page": "984",
    "volume": null
  },
  "authorships": [
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I20089843"
          ],
          "raw_affiliation_string": "Princeton University"
        }
      ],
      "author": {
        "display_name": "Bonan Zhang",
        "id": "https://openalex.org/A5103156267",
        "observed_orcids": [
          "https://orcid.org/0000-0002-7394-7022"
        ],
        "orcid": "https://orcid.org/0000-0002-7394-7022"
      },
      "author_position": "first",
      "countries": [
        "US"
      ],
      "institutions": [
        {
          "country_code": "US",
          "display_name": "Princeton University",
          "id": "https://openalex.org/I20089843",
          "lineage": [
            "https://openalex.org/I20089843"
          ],
          "ror": "https://ror.org/00hx57361",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "Princeton University"
      ],
      "raw_author_name": "Bonan Zhang",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I20089843"
          ],
          "raw_affiliation_string": "Princeton University"
        }
      ],
      "author": {
        "display_name": "Peter Deaville",
        "id": "https://openalex.org/A5005939302",
        "observed_orcids": [
          "https://orcid.org/0000-0001-8029-1060"
        ],
        "orcid": "https://orcid.org/0000-0001-8029-1060"
      },
      "author_position": "middle",
      "countries": [
        "US"
      ],
      "institutions": [
        {
          "country_code": "US",
          "display_name": "Princeton University",
          "id": "https://openalex.org/I20089843",
          "lineage": [
            "https://openalex.org/I20089843"
          ],
          "ror": "https://ror.org/00hx57361",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "Princeton University"
      ],
      "raw_author_name": "Peter Deaville",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I20089843"
          ],
          "raw_affiliation_string": "Princeton University"
        }
      ],
      "author": {
        "display_name": "Naveen Verma",
        "id": "https://openalex.org/A5101645607",
        "observed_orcids": [
          "https://orcid.org/0000-0002-8208-5030"
        ],
        "orcid": "https://orcid.org/0000-0002-8208-5030"
      },
      "author_position": "last",
      "countries": [
        "US"
      ],
      "institutions": [
        {
          "country_code": "US",
          "display_name": "Princeton University",
          "id": "https://openalex.org/I20089843",
          "lineage": [
            "https://openalex.org/I20089843"
          ],
          "ror": "https://ror.org/00hx57361",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "Princeton University"
      ],
      "raw_author_name": "Naveen Verma",
      "raw_orcid": null
    }
  ]
}
```

**Reviewer decision (confirmed in chat): MATCH.**


## 06. pair-7a49f759fc508b5ba2817341bafe2ec4

Task: `RESEARCHER_IDENTITY`. **AI suggestion: UNSURE.**

Rationale: The ORCID, DOI and first author position agree. The archived OpenAlex name is Cyrillic and has different initials.

Review check: Check the work-level author display and the OpenAlex author profile.

### Source A — DBLP

**Victor N. Kravets**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/dblp/dblp-2026-11-01-sample.xml:587) — `DBLP:conf/dac/KravetsK04#1`, line 587.

Work: Implicit enumeration of structural changes in circuit optimization. (2004). Author position 1.

```xml
<inproceedings mdate="2019-06-02" key="conf/dac/KravetsK04">
<author orcid="0000-0002-4475-5427">Victor N. Kravets</author>
<author>Prabhakar Kudva</author>
<title>Implicit enumeration of structural changes in circuit optimization.</title>
<pages>438-441</pages>
<year>2004</year>
<crossref>conf/dac/2004</crossref>
<booktitle>DAC</booktitle>
<ee>https://doi.org/10.1145/996566.996691</ee>
<ee>https://www.wikidata.org/entity/Q59276400</ee>
<url>db/conf/dac/dac2004.html#KravetsK04</url>
</inproceedings>
```

### Source B — OPENALEX

**В. В. Кравец**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/openalex/openalex-works-sample.jsonl:19) — `OPENALEX:W2125803098#1`, line 19.

Work: Implicit enumeration of structural changes in circuit optimization (2004). Author position 1.

```json
{
  "id": "https://openalex.org/W2125803098",
  "doi": "https://doi.org/10.1145/996566.996691",
  "title": "Implicit enumeration of structural changes in circuit optimization",
  "publication_year": 2004,
  "biblio": {
    "first_page": "438",
    "issue": null,
    "last_page": "441",
    "volume": null
  },
  "authorships": [
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I1341412227",
            "https://openalex.org/I4210114115"
          ],
          "raw_affiliation_string": "IBM TJ Watson Research Center, Yorktown Heights, NY"
        }
      ],
      "author": {
        "display_name": "В. В. Кравец",
        "id": "https://openalex.org/A5038911613",
        "observed_orcids": [
          "https://orcid.org/0000-0002-4475-5427"
        ],
        "orcid": "https://orcid.org/0000-0002-4475-5427"
      },
      "author_position": "first",
      "countries": [
        "US"
      ],
      "institutions": [
        {
          "country_code": "US",
          "display_name": "IBM (United States)",
          "id": "https://openalex.org/I1341412227",
          "lineage": [
            "https://openalex.org/I1341412227"
          ],
          "ror": "https://ror.org/05hh8d621",
          "type": "company"
        },
        {
          "country_code": "US",
          "display_name": "IBM Research - Thomas J. Watson Research Center",
          "id": "https://openalex.org/I4210114115",
          "lineage": [
            "https://openalex.org/I1341412227",
            "https://openalex.org/I4210114115"
          ],
          "ror": "https://ror.org/0265w5591",
          "type": "facility"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "IBM TJ Watson Research Center, Yorktown Heights, NY"
      ],
      "raw_author_name": "Victor N. Kravets",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I1341412227",
            "https://openalex.org/I4210114115"
          ],
          "raw_affiliation_string": "IBM TJ Watson Research Center, Yorktown Heights, NY"
        }
      ],
      "author": {
        "display_name": "Prabhakar N. Kudva",
        "id": "https://openalex.org/A5080747890",
        "observed_orcids": [
          "https://orcid.org/0000-0003-0854-8612"
        ],
        "orcid": "https://orcid.org/0000-0003-0854-8612"
      },
      "author_position": "last",
      "countries": [
        "US"
      ],
      "institutions": [
        {
          "country_code": "US",
          "display_name": "IBM (United States)",
          "id": "https://openalex.org/I1341412227",
          "lineage": [
            "https://openalex.org/I1341412227"
          ],
          "ror": "https://ror.org/05hh8d621",
          "type": "company"
        },
        {
          "country_code": "US",
          "display_name": "IBM Research - Thomas J. Watson Research Center",
          "id": "https://openalex.org/I4210114115",
          "lineage": [
            "https://openalex.org/I1341412227",
            "https://openalex.org/I4210114115"
          ],
          "ror": "https://ror.org/0265w5591",
          "type": "facility"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "IBM TJ Watson Research Center, Yorktown Heights, NY"
      ],
      "raw_author_name": "Prabhakar Kudva",
      "raw_orcid": null
    }
  ]
}
```

**Reviewer decision (confirmed in chat): MATCH.**

The reviewer found Victor N. Kravets listed first on OpenAlex work W2125803098 for DOI 10.1145/996566.996691. Profile A5038911613 includes Victor N. Kravets among its observed names and reports ORCID 0000-0002-4475-5427, which also appears in DBLP.

## 07. pair-b6c0ea71577617e33c55dd8efd301e04

Task: `WORK_RESOLUTION`. **AI suggestion: MATCH.**

Rationale: The title, year and five-author roster agree. The final two authors appear in a different order, and the ACM and IEEE DOIs differ.

Review check: Check whether both DOIs describe the same intellectual work. The archived metadata does not establish a version link.

### Source A — DBLP

**A Novel VLSI Layout Fabric for Deep Sub-Micron Applications.**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/dblp/dblp-2026-11-01-sample.xml:646) — `DBLP:conf/dac/KhatriMBOS99`, line 646.

```xml
<inproceedings mdate="2018-11-06" key="conf/dac/KhatriMBOS99">
<author>Sunil P. Khatri</author>
<author>Amit Mehrotra</author>
<author>Robert K. Brayton</author>
<author>Ralph H. J. M. Otten</author>
<author>Alberto L. Sangiovanni-Vincentelli</author>
<title>A Novel VLSI Layout Fabric for Deep Sub-Micron Applications.</title>
<pages>491-496</pages>
<year>1999</year>
<crossref>conf/dac/1999</crossref>
<booktitle>DAC</booktitle>
<ee>https://doi.org/10.1145/309847.309985</ee>
<url>db/conf/dac/dac99.html#KhatriMBOS99</url>
</inproceedings>
```

### Source B — OPENALEX

**A novel VLSI layout fabric for deep sub-micron applications**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/openalex/openalex-works-sample.jsonl:24) — `OPENALEX:W2049389210`, line 24.

```json
{
  "id": "https://openalex.org/W2049389210",
  "doi": "https://doi.org/10.1109/dac.1999.781365",
  "title": "A novel VLSI layout fabric for deep sub-micron applications",
  "publication_year": 1999,
  "biblio": {
    "first_page": "491",
    "issue": null,
    "last_page": "496",
    "volume": null
  },
  "authorships": [
    {
      "affiliations": [],
      "author": {
        "display_name": "Sunil P. Khatri",
        "id": "https://openalex.org/A5021685706",
        "observed_orcids": [
          "https://orcid.org/0000-0001-7134-9929"
        ],
        "orcid": "https://orcid.org/0000-0001-7134-9929"
      },
      "author_position": "first",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [],
      "raw_author_name": "S.P. Khatri",
      "raw_orcid": null
    },
    {
      "affiliations": [],
      "author": {
        "display_name": "Amit P. Mehrotra",
        "id": "https://openalex.org/A5110736159",
        "observed_orcids": [
          "https://orcid.org/0009-0008-6758-3294"
        ],
        "orcid": "https://orcid.org/0009-0008-6758-3294"
      },
      "author_position": "middle",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [],
      "raw_author_name": "A. Mehrotra",
      "raw_orcid": null
    },
    {
      "affiliations": [],
      "author": {
        "display_name": "Robert K. Brayton",
        "id": "https://openalex.org/A5064568178",
        "observed_orcids": [
          "https://orcid.org/0000-0002-3861-1718"
        ],
        "orcid": "https://orcid.org/0000-0002-3861-1718"
      },
      "author_position": "middle",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [],
      "raw_author_name": "R.K. Brayton",
      "raw_orcid": null
    },
    {
      "affiliations": [],
      "author": {
        "display_name": "A. Sangiovanni-Vincentelli",
        "id": "https://openalex.org/A5160456309",
        "observed_orcids": [],
        "orcid": null
      },
      "author_position": "middle",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [],
      "raw_author_name": "A. Sangiovanni-Vincentelli",
      "raw_orcid": null
    },
    {
      "affiliations": [],
      "author": {
        "display_name": "R.H.J.M. Otten",
        "id": "https://openalex.org/A5160536768",
        "observed_orcids": [],
        "orcid": null
      },
      "author_position": "last",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [],
      "raw_author_name": "R.H.J.M. Otten",
      "raw_orcid": null
    }
  ]
}
```

**Reviewer decision (confirmed in chat): MATCH.**


## 08. pair-89aa1413ba4ac44d74c70a174c39b295

Task: `WORK_RESOLUTION`. **AI suggestion: MATCH.**

Rationale: The DOI, title, year and authors Kaijian Shi and Graig Godwin agree.

Review check: Check the work type and version in both records.

### Source A — CROSSREF

**Hybrid hierarchical timing closure methodology for a high performance and low power DSP**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/crossref/crossref-works-sample.jsonl:15) — `CROSSREF:10.1145/775832.776046`, line 15.

```json
{
  "DOI": "10.1145/775832.776046",
  "title": [
    "Hybrid hierarchical timing closure methodology for a high performance and low power DSP"
  ],
  "published": {
    "date-parts": [
      [
        2003,
        6,
        2
      ]
    ]
  },
  "page": "850-855",
  "author": [
    {
      "affiliation": [
        {
          "name": "Professional Services, Synopsys Inc., Dallas, TX"
        }
      ],
      "family": "Shi",
      "given": "Kaijian",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "first"
    },
    {
      "affiliation": [
        {
          "name": "Texas Instruments, Inc., Dallas, TX"
        }
      ],
      "family": "Godwin",
      "given": "Graig",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    }
  ],
  "chair": null,
  "relation": {},
  "update-to": null,
  "updated-by": null
}
```

### Source B — OPENALEX

**Hybrid hierarchical timing closure methodology for a high performance and low power DSP**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/openalex/openalex-works-sample.jsonl:15) — `OPENALEX:W2148806342`, line 15.

```json
{
  "id": "https://openalex.org/W2148806342",
  "doi": "https://doi.org/10.1145/775832.776046",
  "title": "Hybrid hierarchical timing closure methodology for a high performance and low power DSP",
  "publication_year": 2003,
  "biblio": {
    "first_page": "850",
    "issue": null,
    "last_page": "855",
    "volume": null
  },
  "authorships": [
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I4210088951"
          ],
          "raw_affiliation_string": "Professional Services, Synopsys Inc., Dallas, TX"
        }
      ],
      "author": {
        "display_name": "Kaijian Shi",
        "id": "https://openalex.org/A5109555920",
        "observed_orcids": [],
        "orcid": null
      },
      "author_position": "first",
      "countries": [
        "US"
      ],
      "institutions": [
        {
          "country_code": "US",
          "display_name": "Synopsys (United States)",
          "id": "https://openalex.org/I4210088951",
          "lineage": [
            "https://openalex.org/I4210088951"
          ],
          "ror": "https://ror.org/013by2m91",
          "type": "company"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "Professional Services, Synopsys Inc., Dallas, TX"
      ],
      "raw_author_name": "Kaijian Shi",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I74760111"
          ],
          "raw_affiliation_string": "Texas Instruments, Inc., Dallas, TX"
        }
      ],
      "author": {
        "display_name": "Graig Godwin",
        "id": "https://openalex.org/A5020133642",
        "observed_orcids": [],
        "orcid": null
      },
      "author_position": "last",
      "countries": [
        "US"
      ],
      "institutions": [
        {
          "country_code": "US",
          "display_name": "Texas Instruments (United States)",
          "id": "https://openalex.org/I74760111",
          "lineage": [
            "https://openalex.org/I74760111"
          ],
          "ror": "https://ror.org/03vsmv677",
          "type": "company"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "Texas Instruments, Inc., Dallas, TX"
      ],
      "raw_author_name": "Graig Godwin",
      "raw_orcid": null
    }
  ]
}
```

**Reviewer decision (confirmed in chat): MATCH.**


## 09. pair-b96403e4b96cd508aaccb191caac6543

Task: `RESEARCHER_IDENTITY`. **AI suggestion: NON_MATCH.**

Rationale: Position 2 is Sünke Mehrgardt in Crossref and Walden C. Rhines in DBLP. Both appear separately on the same panel.

Review check: Crossref lists Newton separately as chair. DBLP puts him first.

### Source A — CROSSREF

**Sünke Mehrgardt**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/crossref/crossref-works-sample.jsonl:1) — `CROSSREF:10.1145/337292.337434#2`, line 1.

Work: Embedded systems design in the new millennium (panel session) (2000). Author position 2.

```json
{
  "DOI": "10.1145/337292.337434",
  "title": [
    "Embedded systems design in the new millennium (panel session)"
  ],
  "published": {
    "date-parts": [
      [
        2000
      ]
    ]
  },
  "page": "338-339",
  "author": [
    {
      "affiliation": [],
      "family": "Rhines",
      "given": "Walden C.",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "affiliation": [],
      "family": "Mehrgardt",
      "given": "Sünke",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "affiliation": [],
      "family": "Samueli",
      "given": "Henry",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "affiliation": [],
      "family": "Brown",
      "given": "Tudor",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    }
  ],
  "chair": [
    {
      "affiliation": [],
      "family": "Newton",
      "given": "A. Richard",
      "role": [
        {
          "role": "chair",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "first"
    }
  ],
  "relation": {},
  "update-to": null,
  "updated-by": null
}
```

### Source B — DBLP

**Walden C. Rhines**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/dblp/dblp-2026-11-01-sample.xml:336) — `DBLP:conf/dac/NewtonRMSB00#2`, line 336.

Work: Embedded systems design in the new millennium (panel session). (2000). Author position 2.

```xml
<inproceedings mdate="2018-11-06" key="conf/dac/NewtonRMSB00">
<author>A. Richard Newton</author>
<author>Walden C. Rhines</author>
<author>S&uuml;nke Mehrgardt</author>
<author>Henry Samueli</author>
<author>Tudor Brown</author>
<title>Embedded systems design in the new millennium (panel session).</title>
<pages>338-339</pages>
<year>2000</year>
<crossref>conf/dac/2000</crossref>
<booktitle>DAC</booktitle>
<ee>https://doi.org/10.1145/337292.337434</ee>
<url>db/conf/dac/dac2000.html#NewtonRMSB00</url>
</inproceedings>
```

**Reviewer decision (confirmed in chat): NON_MATCH.**

The reviewer found Sünke Mehrgardt and Walden C. Rhines listed separately on ACM. ACM lists A. Richard Newton as chair. DBLP puts Newton first, so Crossref position 2 selects Sünke and DBLP position 2 selects Walden.

## 10. pair-f71392c132d991539c64a6a1096ce959

Task: `RESEARCHER_IDENTITY`. **AI suggestion: MATCH.**

Rationale: The DOI, fourth author position and coauthors agree. Hugo De Man and H. De Man are consistent.

Review check: Check the abbreviated name. Only OpenAlex supplies an ORCID.

### Source A — DBLP

**Hugo De Man**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/dblp/dblp-2026-11-01-sample.xml:378) — `DBLP:conf/dac/SixCRM86#4`, line 378.

Work: An intelligent module generator environment. (1986). Author position 4.

```xml
<inproceedings mdate="2018-11-06" key="conf/dac/SixCRM86">
<author>Paul Six</author>
<author>Luc J. M. Claesen</author>
<author>Jan M. Rabaey</author>
<author>Hugo De Man</author>
<title>An intelligent module generator environment.</title>
<pages>730-735</pages>
<year>1986</year>
<crossref>conf/dac/1986</crossref>
<booktitle>DAC</booktitle>
<ee>https://doi.org/10.1145/318013.318151</ee>
<url>db/conf/dac/dac1986.html#SixCRM86</url>
</inproceedings>
```

### Source B — OPENALEX

**H. De Man**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/openalex/openalex-works-sample.jsonl:3) — `OPENALEX:W4248952090#4`, line 3.

Work: An intelligent module generator environment (1986). Author position 4.

```json
{
  "id": "https://openalex.org/W4248952090",
  "doi": "https://doi.org/10.1145/318013.318151",
  "title": "An intelligent module generator environment",
  "publication_year": 1986,
  "biblio": {
    "first_page": "730",
    "issue": null,
    "last_page": "735",
    "volume": null
  },
  "authorships": [
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I4210114974"
          ],
          "raw_affiliation_string": "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
        }
      ],
      "author": {
        "display_name": "Paul Six",
        "id": "https://openalex.org/A5065421429",
        "observed_orcids": [],
        "orcid": null
      },
      "author_position": "first",
      "countries": [
        "BE"
      ],
      "institutions": [
        {
          "country_code": "BE",
          "display_name": "IMEC",
          "id": "https://openalex.org/I4210114974",
          "lineage": [
            "https://openalex.org/I4210114974"
          ],
          "ror": "https://ror.org/02kcbn207",
          "type": "nonprofit"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
      ],
      "raw_author_name": "P. Six",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I4210114974"
          ],
          "raw_affiliation_string": "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
        }
      ],
      "author": {
        "display_name": "Luc Claesen",
        "id": "https://openalex.org/A5023776065",
        "observed_orcids": [
          "https://orcid.org/0000-0003-0405-6290"
        ],
        "orcid": "https://orcid.org/0000-0003-0405-6290"
      },
      "author_position": "middle",
      "countries": [
        "BE"
      ],
      "institutions": [
        {
          "country_code": "BE",
          "display_name": "IMEC",
          "id": "https://openalex.org/I4210114974",
          "lineage": [
            "https://openalex.org/I4210114974"
          ],
          "ror": "https://ror.org/02kcbn207",
          "type": "nonprofit"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
      ],
      "raw_author_name": "L. Claesen",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I4210114974"
          ],
          "raw_affiliation_string": "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
        }
      ],
      "author": {
        "display_name": "Jan M. Rabaey",
        "id": "https://openalex.org/A5088933304",
        "observed_orcids": [
          "https://orcid.org/0000-0001-6290-4855"
        ],
        "orcid": "https://orcid.org/0000-0001-6290-4855"
      },
      "author_position": "middle",
      "countries": [
        "BE"
      ],
      "institutions": [
        {
          "country_code": "BE",
          "display_name": "IMEC",
          "id": "https://openalex.org/I4210114974",
          "lineage": [
            "https://openalex.org/I4210114974"
          ],
          "ror": "https://ror.org/02kcbn207",
          "type": "nonprofit"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
      ],
      "raw_author_name": "J. Rabaey",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I4210114974"
          ],
          "raw_affiliation_string": "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
        }
      ],
      "author": {
        "display_name": "H. De Man",
        "id": "https://openalex.org/A5003860948",
        "observed_orcids": [
          "https://orcid.org/0000-0002-5053-2326"
        ],
        "orcid": "https://orcid.org/0000-0002-5053-2326"
      },
      "author_position": "last",
      "countries": [
        "BE"
      ],
      "institutions": [
        {
          "country_code": "BE",
          "display_name": "IMEC",
          "id": "https://openalex.org/I4210114974",
          "lineage": [
            "https://openalex.org/I4210114974"
          ],
          "ror": "https://ror.org/02kcbn207",
          "type": "nonprofit"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
      ],
      "raw_author_name": "H. De Man",
      "raw_orcid": null
    }
  ]
}
```

**Reviewer decision (confirmed in chat): MATCH.**


## 11. pair-8578c9ffd7ce2aeaa7417a294767ae7c

Task: `RESEARCHER_IDENTITY`. **AI suggestion: MATCH.**

Rationale: The DOI, second author position and three coauthors agree. L. Claesen and Luc Claesen are consistent.

Review check: Check the abbreviated name and the source author list.

### Source A — CROSSREF

**L. Claesen**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/crossref/crossref-works-sample.jsonl:3) — `CROSSREF:10.1145/318013.318151#2`, line 3.

Work: An intelligent module generator environment (1986). Author position 2.

```json
{
  "DOI": "10.1145/318013.318151",
  "title": [
    "An intelligent module generator environment"
  ],
  "published": {
    "date-parts": [
      [
        1986
      ]
    ]
  },
  "page": "730-735",
  "author": [
    {
      "affiliation": [],
      "family": "Six",
      "given": "P.",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "first"
    },
    {
      "affiliation": [],
      "family": "Claesen",
      "given": "L.",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "affiliation": [],
      "family": "Rabaey",
      "given": "J.",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "affiliation": [],
      "family": "De Man",
      "given": "H.",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    }
  ],
  "chair": null,
  "relation": {},
  "update-to": null,
  "updated-by": null
}
```

### Source B — OPENALEX

**Luc Claesen**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/openalex/openalex-works-sample.jsonl:3) — `OPENALEX:W4248952090#2`, line 3.

Work: An intelligent module generator environment (1986). Author position 2.

```json
{
  "id": "https://openalex.org/W4248952090",
  "doi": "https://doi.org/10.1145/318013.318151",
  "title": "An intelligent module generator environment",
  "publication_year": 1986,
  "biblio": {
    "first_page": "730",
    "issue": null,
    "last_page": "735",
    "volume": null
  },
  "authorships": [
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I4210114974"
          ],
          "raw_affiliation_string": "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
        }
      ],
      "author": {
        "display_name": "Paul Six",
        "id": "https://openalex.org/A5065421429",
        "observed_orcids": [],
        "orcid": null
      },
      "author_position": "first",
      "countries": [
        "BE"
      ],
      "institutions": [
        {
          "country_code": "BE",
          "display_name": "IMEC",
          "id": "https://openalex.org/I4210114974",
          "lineage": [
            "https://openalex.org/I4210114974"
          ],
          "ror": "https://ror.org/02kcbn207",
          "type": "nonprofit"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
      ],
      "raw_author_name": "P. Six",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I4210114974"
          ],
          "raw_affiliation_string": "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
        }
      ],
      "author": {
        "display_name": "Luc Claesen",
        "id": "https://openalex.org/A5023776065",
        "observed_orcids": [
          "https://orcid.org/0000-0003-0405-6290"
        ],
        "orcid": "https://orcid.org/0000-0003-0405-6290"
      },
      "author_position": "middle",
      "countries": [
        "BE"
      ],
      "institutions": [
        {
          "country_code": "BE",
          "display_name": "IMEC",
          "id": "https://openalex.org/I4210114974",
          "lineage": [
            "https://openalex.org/I4210114974"
          ],
          "ror": "https://ror.org/02kcbn207",
          "type": "nonprofit"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
      ],
      "raw_author_name": "L. Claesen",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I4210114974"
          ],
          "raw_affiliation_string": "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
        }
      ],
      "author": {
        "display_name": "Jan M. Rabaey",
        "id": "https://openalex.org/A5088933304",
        "observed_orcids": [
          "https://orcid.org/0000-0001-6290-4855"
        ],
        "orcid": "https://orcid.org/0000-0001-6290-4855"
      },
      "author_position": "middle",
      "countries": [
        "BE"
      ],
      "institutions": [
        {
          "country_code": "BE",
          "display_name": "IMEC",
          "id": "https://openalex.org/I4210114974",
          "lineage": [
            "https://openalex.org/I4210114974"
          ],
          "ror": "https://ror.org/02kcbn207",
          "type": "nonprofit"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
      ],
      "raw_author_name": "J. Rabaey",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I4210114974"
          ],
          "raw_affiliation_string": "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
        }
      ],
      "author": {
        "display_name": "H. De Man",
        "id": "https://openalex.org/A5003860948",
        "observed_orcids": [
          "https://orcid.org/0000-0002-5053-2326"
        ],
        "orcid": "https://orcid.org/0000-0002-5053-2326"
      },
      "author_position": "last",
      "countries": [
        "BE"
      ],
      "institutions": [
        {
          "country_code": "BE",
          "display_name": "IMEC",
          "id": "https://openalex.org/I4210114974",
          "lineage": [
            "https://openalex.org/I4210114974"
          ],
          "ror": "https://ror.org/02kcbn207",
          "type": "nonprofit"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
      ],
      "raw_author_name": "H. De Man",
      "raw_orcid": null
    }
  ]
}
```

**Reviewer decision (confirmed in chat): MATCH.**


## 12. pair-ba96e21e1bb801236bb64495672bd45c

Task: `RESEARCHER_IDENTITY`. **AI suggestion: MATCH.**

Rationale: The name Jaskirat Singh, first author position, title, year and four-author roster agree. The ACM and IEEE DOIs differ.

Review check: Check whether the two DOIs describe the same paper. Only OpenAlex supplies an ORCID.

### Source A — DBLP

**Jaskirat Singh**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/dblp/dblp-2026-11-01-sample.xml:451) — `DBLP:conf/dac/SinghNLS05#1`, line 451.

Work: Robust gate sizing by geometric programming. (2005). Author position 1.

```xml
<inproceedings mdate="2018-11-06" key="conf/dac/SinghNLS05">
<author>Jaskirat Singh</author>
<author>Vidyasagar Nookala</author>
<author>Zhi-Quan Luo</author>
<author>Sachin S. Sapatnekar</author>
<title>Robust gate sizing by geometric programming.</title>
<pages>315-320</pages>
<year>2005</year>
<crossref>conf/dac/2005</crossref>
<booktitle>DAC</booktitle>
<ee>https://doi.org/10.1145/1065579.1065662</ee>
<url>db/conf/dac/dac2005.html#SinghNLS05</url>
</inproceedings>
```

### Source B — OPENALEX

**Jaskirat Singh**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/openalex/openalex-works-sample.jsonl:9) — `OPENALEX:W2131909792#1`, line 9.

Work: Robust gate sizing by geometric programming (2005). Author position 1.

```json
{
  "id": "https://openalex.org/W2131909792",
  "doi": "https://doi.org/10.1109/dac.2005.193824",
  "title": "Robust gate sizing by geometric programming",
  "publication_year": 2005,
  "biblio": {
    "first_page": "315",
    "issue": null,
    "last_page": "315",
    "volume": null
  },
  "authorships": [
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I130238516"
          ],
          "raw_affiliation_string": "University of Minnesota, Minneapolis, MN"
        }
      ],
      "author": {
        "display_name": "Jaskirat Singh",
        "id": "https://openalex.org/A5042216551",
        "observed_orcids": [
          "https://orcid.org/0000-0002-2531-7878"
        ],
        "orcid": "https://orcid.org/0000-0002-2531-7878"
      },
      "author_position": "first",
      "countries": [
        "US"
      ],
      "institutions": [
        {
          "country_code": "US",
          "display_name": "University of Minnesota",
          "id": "https://openalex.org/I130238516",
          "lineage": [
            "https://openalex.org/I130238516"
          ],
          "ror": "https://ror.org/017zqws13",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "University of Minnesota, Minneapolis, MN"
      ],
      "raw_author_name": "J. Singh",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I130238516"
          ],
          "raw_affiliation_string": "University of Minnesota, Minneapolis, MN"
        }
      ],
      "author": {
        "display_name": "Vidyasagar Nookala",
        "id": "https://openalex.org/A5071709691",
        "observed_orcids": [],
        "orcid": null
      },
      "author_position": "middle",
      "countries": [
        "US"
      ],
      "institutions": [
        {
          "country_code": "US",
          "display_name": "University of Minnesota",
          "id": "https://openalex.org/I130238516",
          "lineage": [
            "https://openalex.org/I130238516"
          ],
          "ror": "https://ror.org/017zqws13",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "University of Minnesota, Minneapolis, MN"
      ],
      "raw_author_name": "V. Nookala",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I130238516"
          ],
          "raw_affiliation_string": "University of Minnesota, Minneapolis, MN"
        },
        {
          "institution_ids": [
            "https://openalex.org/I130238516"
          ],
          "raw_affiliation_string": "Dept. of Electr. & Comput. Eng., Minnesota Univ., , USA"
        }
      ],
      "author": {
        "display_name": "Zhi-Quan Tom Luo",
        "id": "https://openalex.org/A5101766226",
        "observed_orcids": [
          "https://orcid.org/0000-0003-3995-914X"
        ],
        "orcid": "https://orcid.org/0000-0003-3995-914X"
      },
      "author_position": "middle",
      "countries": [
        "US"
      ],
      "institutions": [
        {
          "country_code": "US",
          "display_name": "University of Minnesota",
          "id": "https://openalex.org/I130238516",
          "lineage": [
            "https://openalex.org/I130238516"
          ],
          "ror": "https://ror.org/017zqws13",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "University of Minnesota, Minneapolis, MN",
        "Dept. of Electr. & Comput. Eng., Minnesota Univ., , USA"
      ],
      "raw_author_name": "Zhi-Quan Luo",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I130238516"
          ],
          "raw_affiliation_string": "University of Minnesota, Minneapolis, MN"
        },
        {
          "institution_ids": [
            "https://openalex.org/I130238516"
          ],
          "raw_affiliation_string": "Dept. of Electr. & Comput. Eng., Minnesota Univ., , USA"
        }
      ],
      "author": {
        "display_name": "Sachin S. Sapatnekar",
        "id": "https://openalex.org/A5068714995",
        "observed_orcids": [
          "https://orcid.org/0000-0002-5353-2364"
        ],
        "orcid": "https://orcid.org/0000-0002-5353-2364"
      },
      "author_position": "last",
      "countries": [
        "US"
      ],
      "institutions": [
        {
          "country_code": "US",
          "display_name": "University of Minnesota",
          "id": "https://openalex.org/I130238516",
          "lineage": [
            "https://openalex.org/I130238516"
          ],
          "ror": "https://ror.org/017zqws13",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "University of Minnesota, Minneapolis, MN",
        "Dept. of Electr. & Comput. Eng., Minnesota Univ., , USA"
      ],
      "raw_author_name": "S. Sapatnekar",
      "raw_orcid": null
    }
  ]
}
```

**Reviewer decision (confirmed in chat): MATCH.**


## 13. pair-db10ed23e9d453880d96e45d6a421885

Task: `RESEARCHER_IDENTITY`. **AI suggestion: UNSURE.**

Rationale: Two papers in related fields credit Yao-Wen Chang in 2000 and 2025. The archived records contain no linking author identifier.

Review check: Check whether both records link to the same author profile.

### Source A — DBLP

**Yao-Wen Chang**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/dblp/dblp-2026-11-01-sample.xml:809) — `DBLP:conf/dac/ChangC00#1`, line 809.

Work: An architecture-driven metric for simultaneous placement and global routing for FPGAs. (2000). Author position 1.

```xml
<inproceedings mdate="2018-11-06" key="conf/dac/ChangC00">
<author>Yao-Wen Chang</author>
<author>Yu-Tsang Chang</author>
<title>An architecture-driven metric for simultaneous placement and global routing for FPGAs.</title>
<pages>567-572</pages>
<year>2000</year>
<crossref>conf/dac/2000</crossref>
<booktitle>DAC</booktitle>
<ee>https://doi.org/10.1145/337292.337582</ee>
<url>db/conf/dac/dac2000.html#ChangC00</url>
</inproceedings>
```

### Source B — DBLP

**Yao-Wen Chang**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/dblp/dblp-2026-11-01-sample.xml:820) — `DBLP:conf/dac/ChiangCLCHCC25#6`, line 820.

Work: Late Breaking Results: Scalable GPU-Friendly Parallelization for Sweep-Based Maze Routing. (2025). Author position 6.

```xml
<inproceedings mdate="2026-07-10" key="conf/dac/ChiangCLCHCC25">
<author orcid="0000-0001-6258-3588">Cheng-Yu Chiang</author>
<author>Zong-Ying Cai</author>
<author>Chao-Chi Lan</author>
<author>Yan-Jen Chen</author>
<author>Yang Hsu</author>
<author>Yao-Wen Chang</author>
<author>Hung-Ming Chen</author>
<title>Late Breaking Results: Scalable GPU-Friendly Parallelization for Sweep-Based Maze Routing.</title>
<pages>1-2</pages>
<year>2025</year>
<booktitle>DAC</booktitle>
<ee>https://doi.org/10.1109/DAC63849.2025.11132843</ee>
<crossref>conf/dac/2025</crossref>
<url>db/conf/dac/dac2025.html#ChiangCLCHCC25</url>
<stream>streams/conf/dac</stream>
</inproceedings>
```

**Reviewer decision (confirmed in chat): MATCH.**

Both the DAC 2000 and DAC 2025 papers link Yao-Wen Chang to the same DBLP author profile (https://dblp.org/pid/c/YaoWenChang.html).

## 14. pair-e18d9c0c2f6348baf80487a8c34b3144

Task: `RESEARCHER_IDENTITY`. **AI suggestion: MATCH.**

Rationale: The DOI, second author position, coauthor Mario R. Casu and Politecnico di Torino/CERCOM affiliation agree.

Review check: Check the abbreviated given name.

### Source A — CROSSREF

**Luca Macchiarulo**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/crossref/crossref-works-sample.jsonl:7) — `CROSSREF:10.1145/996566.996725#2`, line 7.

Work: A new approach to latency insensitive design (2004). Author position 2.

```json
{
  "DOI": "10.1145/996566.996725",
  "title": [
    "A new approach to latency insensitive design"
  ],
  "published": {
    "date-parts": [
      [
        2004,
        6,
        7
      ]
    ]
  },
  "page": "576-581",
  "author": [
    {
      "affiliation": [
        {
          "name": "Politecnico di Torino/CERCOM, Torino, Italy"
        }
      ],
      "family": "Casu",
      "given": "Mario R.",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "first"
    },
    {
      "affiliation": [
        {
          "name": "Politecnico di Torino/CERCOM, Torino, Italy"
        }
      ],
      "family": "Macchiarulo",
      "given": "Luca",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    }
  ],
  "chair": null,
  "relation": {},
  "update-to": null,
  "updated-by": null
}
```

### Source B — OPENALEX

**L. Macchiarulo**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/openalex/openalex-works-sample.jsonl:7) — `OPENALEX:W2144148413#2`, line 7.

Work: A new approach to latency insensitive design (2004). Author position 2.

```json
{
  "id": "https://openalex.org/W2144148413",
  "doi": "https://doi.org/10.1145/996566.996725",
  "title": "A new approach to latency insensitive design",
  "publication_year": 2004,
  "biblio": {
    "first_page": "576",
    "issue": null,
    "last_page": "581",
    "volume": null
  },
  "authorships": [
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I177477856"
          ],
          "raw_affiliation_string": "Politecnico di Torino/CERCOM, Torino, Italy"
        }
      ],
      "author": {
        "display_name": "Mario R. Casu",
        "id": "https://openalex.org/A5036528695",
        "observed_orcids": [
          "https://orcid.org/0000-0002-1026-0178"
        ],
        "orcid": "https://orcid.org/0000-0002-1026-0178"
      },
      "author_position": "first",
      "countries": [
        "IT"
      ],
      "institutions": [
        {
          "country_code": "IT",
          "display_name": "Politecnico di Torino",
          "id": "https://openalex.org/I177477856",
          "lineage": [
            "https://openalex.org/I177477856"
          ],
          "ror": "https://ror.org/00bgk9508",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "Politecnico di Torino/CERCOM, Torino, Italy"
      ],
      "raw_author_name": "Mario R. Casu",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I177477856"
          ],
          "raw_affiliation_string": "Politecnico di Torino/CERCOM, Torino, Italy"
        }
      ],
      "author": {
        "display_name": "L. Macchiarulo",
        "id": "https://openalex.org/A5052069851",
        "observed_orcids": [
          "https://orcid.org/0009-0004-1141-0344"
        ],
        "orcid": "https://orcid.org/0009-0004-1141-0344"
      },
      "author_position": "last",
      "countries": [
        "IT"
      ],
      "institutions": [
        {
          "country_code": "IT",
          "display_name": "Politecnico di Torino",
          "id": "https://openalex.org/I177477856",
          "lineage": [
            "https://openalex.org/I177477856"
          ],
          "ror": "https://ror.org/00bgk9508",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "Politecnico di Torino/CERCOM, Torino, Italy"
      ],
      "raw_author_name": "Luca Macchiarulo",
      "raw_orcid": null
    }
  ]
}
```

**Reviewer decision (confirmed in chat): MATCH.**


## 15. pair-119a3caf37bb6d802bdf625b8c325b87

Task: `RESEARCHER_IDENTITY`. **AI suggestion: MATCH.**

Rationale: The DOI, first author position and coauthors agree. P. Six and Paul Six are consistent.

Review check: Compare the abbreviated name and author roster.

### Source A — CROSSREF

**P. Six**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/crossref/crossref-works-sample.jsonl:3) — `CROSSREF:10.1145/318013.318151#1`, line 3.

Work: An intelligent module generator environment (1986). Author position 1.

```json
{
  "DOI": "10.1145/318013.318151",
  "title": [
    "An intelligent module generator environment"
  ],
  "published": {
    "date-parts": [
      [
        1986
      ]
    ]
  },
  "page": "730-735",
  "author": [
    {
      "affiliation": [],
      "family": "Six",
      "given": "P.",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "first"
    },
    {
      "affiliation": [],
      "family": "Claesen",
      "given": "L.",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "affiliation": [],
      "family": "Rabaey",
      "given": "J.",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "affiliation": [],
      "family": "De Man",
      "given": "H.",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    }
  ],
  "chair": null,
  "relation": {},
  "update-to": null,
  "updated-by": null
}
```

### Source B — OPENALEX

**Paul Six**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/openalex/openalex-works-sample.jsonl:3) — `OPENALEX:W4248952090#1`, line 3.

Work: An intelligent module generator environment (1986). Author position 1.

```json
{
  "id": "https://openalex.org/W4248952090",
  "doi": "https://doi.org/10.1145/318013.318151",
  "title": "An intelligent module generator environment",
  "publication_year": 1986,
  "biblio": {
    "first_page": "730",
    "issue": null,
    "last_page": "735",
    "volume": null
  },
  "authorships": [
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I4210114974"
          ],
          "raw_affiliation_string": "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
        }
      ],
      "author": {
        "display_name": "Paul Six",
        "id": "https://openalex.org/A5065421429",
        "observed_orcids": [],
        "orcid": null
      },
      "author_position": "first",
      "countries": [
        "BE"
      ],
      "institutions": [
        {
          "country_code": "BE",
          "display_name": "IMEC",
          "id": "https://openalex.org/I4210114974",
          "lineage": [
            "https://openalex.org/I4210114974"
          ],
          "ror": "https://ror.org/02kcbn207",
          "type": "nonprofit"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
      ],
      "raw_author_name": "P. Six",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I4210114974"
          ],
          "raw_affiliation_string": "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
        }
      ],
      "author": {
        "display_name": "Luc Claesen",
        "id": "https://openalex.org/A5023776065",
        "observed_orcids": [
          "https://orcid.org/0000-0003-0405-6290"
        ],
        "orcid": "https://orcid.org/0000-0003-0405-6290"
      },
      "author_position": "middle",
      "countries": [
        "BE"
      ],
      "institutions": [
        {
          "country_code": "BE",
          "display_name": "IMEC",
          "id": "https://openalex.org/I4210114974",
          "lineage": [
            "https://openalex.org/I4210114974"
          ],
          "ror": "https://ror.org/02kcbn207",
          "type": "nonprofit"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
      ],
      "raw_author_name": "L. Claesen",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I4210114974"
          ],
          "raw_affiliation_string": "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
        }
      ],
      "author": {
        "display_name": "Jan M. Rabaey",
        "id": "https://openalex.org/A5088933304",
        "observed_orcids": [
          "https://orcid.org/0000-0001-6290-4855"
        ],
        "orcid": "https://orcid.org/0000-0001-6290-4855"
      },
      "author_position": "middle",
      "countries": [
        "BE"
      ],
      "institutions": [
        {
          "country_code": "BE",
          "display_name": "IMEC",
          "id": "https://openalex.org/I4210114974",
          "lineage": [
            "https://openalex.org/I4210114974"
          ],
          "ror": "https://ror.org/02kcbn207",
          "type": "nonprofit"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
      ],
      "raw_author_name": "J. Rabaey",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I4210114974"
          ],
          "raw_affiliation_string": "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
        }
      ],
      "author": {
        "display_name": "H. De Man",
        "id": "https://openalex.org/A5003860948",
        "observed_orcids": [
          "https://orcid.org/0000-0002-5053-2326"
        ],
        "orcid": "https://orcid.org/0000-0002-5053-2326"
      },
      "author_position": "last",
      "countries": [
        "BE"
      ],
      "institutions": [
        {
          "country_code": "BE",
          "display_name": "IMEC",
          "id": "https://openalex.org/I4210114974",
          "lineage": [
            "https://openalex.org/I4210114974"
          ],
          "ror": "https://ror.org/02kcbn207",
          "type": "nonprofit"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "VSDM division of IMEC, Kapeldreef 75, B-3030 Heverlee, Belgium"
      ],
      "raw_author_name": "H. De Man",
      "raw_orcid": null
    }
  ]
}
```

**Reviewer decision (confirmed in chat): MATCH.**


## 16. pair-3ed7ea225d7bdf89df2f46108f3f8d88

Task: `RESEARCHER_IDENTITY`. **AI suggestion: MATCH.**

Rationale: The DOI, name Joon-Sung Yang, third author position, coauthors and Yonsei University affiliation agree.

Review check: Only OpenAlex supplies an ORCID. Check the other evidence across both records.

### Source A — CROSSREF

**Joon-Sung Yang**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/crossref/crossref-works-sample.jsonl:20) — `CROSSREF:10.1145/3489517.3530498#3`, line 20.

Work: Bipolar vector classifier for fault-tolerant deep neural networks (2022). Author position 3.

```json
{
  "DOI": "10.1145/3489517.3530498",
  "title": [
    "Bipolar vector classifier for fault-tolerant deep neural networks"
  ],
  "published": {
    "date-parts": [
      [
        2022,
        7,
        10
      ]
    ]
  },
  "page": "673-678",
  "author": [
    {
      "affiliation": [
        {
          "name": "Sungkyunkwan University, Suwon, South Korea"
        }
      ],
      "family": "Lee",
      "given": "Suyong",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "first"
    },
    {
      "affiliation": [
        {
          "name": "Yonsei University, Seoul, South Korea"
        }
      ],
      "family": "Choi",
      "given": "Insu",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "affiliation": [
        {
          "name": "Engineering, Yonsei University, Seoul, South Korea"
        }
      ],
      "family": "Yang",
      "given": "Joon-Sung",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    }
  ],
  "chair": null,
  "relation": {},
  "update-to": null,
  "updated-by": null
}
```

### Source B — OPENALEX

**Joon-Sung Yang**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/openalex/openalex-works-sample.jsonl:20) — `OPENALEX:W4293261795#3`, line 20.

Work: Bipolar vector classifier for fault-tolerant deep neural networks (2022). Author position 3.

```json
{
  "id": "https://openalex.org/W4293261795",
  "doi": "https://doi.org/10.1145/3489517.3530498",
  "title": "Bipolar vector classifier for fault-tolerant deep neural networks",
  "publication_year": 2022,
  "biblio": {
    "first_page": "673",
    "issue": null,
    "last_page": "678",
    "volume": null
  },
  "authorships": [
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I848706"
          ],
          "raw_affiliation_string": "Sungkyunkwan University, Suwon, South Korea"
        }
      ],
      "author": {
        "display_name": "Suyong Lee",
        "id": null,
        "observed_orcids": [],
        "orcid": null
      },
      "author_position": "first",
      "countries": [
        "KR"
      ],
      "institutions": [
        {
          "country_code": "KR",
          "display_name": "Sungkyunkwan University",
          "id": "https://openalex.org/I848706",
          "lineage": [
            "https://openalex.org/I848706"
          ],
          "ror": "https://ror.org/04q78tk20",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "Sungkyunkwan University, Suwon, South Korea"
      ],
      "raw_author_name": "Suyong Lee",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I193775966"
          ],
          "raw_affiliation_string": "Yonsei University, Seoul, South Korea"
        }
      ],
      "author": {
        "display_name": "Insu Choi",
        "id": null,
        "observed_orcids": [],
        "orcid": null
      },
      "author_position": "middle",
      "countries": [
        "KR"
      ],
      "institutions": [
        {
          "country_code": "KR",
          "display_name": "Yonsei University",
          "id": "https://openalex.org/I193775966",
          "lineage": [
            "https://openalex.org/I193775966"
          ],
          "ror": "https://ror.org/01wjejq96",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "Yonsei University, Seoul, South Korea"
      ],
      "raw_author_name": "Insu Choi",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [
            "https://openalex.org/I193775966"
          ],
          "raw_affiliation_string": "Engineering, Yonsei University, Seoul, South Korea"
        }
      ],
      "author": {
        "display_name": "Joon-Sung Yang",
        "id": "https://openalex.org/A5026627679",
        "observed_orcids": [
          "https://orcid.org/0000-0002-1502-5353"
        ],
        "orcid": "https://orcid.org/0000-0002-1502-5353"
      },
      "author_position": "last",
      "countries": [
        "KR"
      ],
      "institutions": [
        {
          "country_code": "KR",
          "display_name": "Yonsei University",
          "id": "https://openalex.org/I193775966",
          "lineage": [
            "https://openalex.org/I193775966"
          ],
          "ror": "https://ror.org/01wjejq96",
          "type": "education"
        }
      ],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        "Engineering, Yonsei University, Seoul, South Korea"
      ],
      "raw_author_name": "Joon-Sung Yang",
      "raw_orcid": null
    }
  ]
}
```

**Reviewer decision (confirmed in chat): MATCH.**


## 17. pair-b20d5e6828c90e207315e167111ed741

Task: `RESEARCHER_IDENTITY`. **AI suggestion: NON_MATCH.**

Rationale: Position 4 is Tudor Brown in Crossref and Henry Samueli in DBLP. Both appear separately on the panel.

Review check: Crossref lists Newton separately as chair. DBLP puts him first.

### Source A — CROSSREF

**Tudor Brown**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/crossref/crossref-works-sample.jsonl:1) — `CROSSREF:10.1145/337292.337434#4`, line 1.

Work: Embedded systems design in the new millennium (panel session) (2000). Author position 4.

```json
{
  "DOI": "10.1145/337292.337434",
  "title": [
    "Embedded systems design in the new millennium (panel session)"
  ],
  "published": {
    "date-parts": [
      [
        2000
      ]
    ]
  },
  "page": "338-339",
  "author": [
    {
      "affiliation": [],
      "family": "Rhines",
      "given": "Walden C.",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "affiliation": [],
      "family": "Mehrgardt",
      "given": "Sünke",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "affiliation": [],
      "family": "Samueli",
      "given": "Henry",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "affiliation": [],
      "family": "Brown",
      "given": "Tudor",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    }
  ],
  "chair": [
    {
      "affiliation": [],
      "family": "Newton",
      "given": "A. Richard",
      "role": [
        {
          "role": "chair",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "first"
    }
  ],
  "relation": {},
  "update-to": null,
  "updated-by": null
}
```

### Source B — DBLP

**Henry Samueli**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/dblp/dblp-2026-11-01-sample.xml:336) — `DBLP:conf/dac/NewtonRMSB00#4`, line 336.

Work: Embedded systems design in the new millennium (panel session). (2000). Author position 4.

```xml
<inproceedings mdate="2018-11-06" key="conf/dac/NewtonRMSB00">
<author>A. Richard Newton</author>
<author>Walden C. Rhines</author>
<author>S&uuml;nke Mehrgardt</author>
<author>Henry Samueli</author>
<author>Tudor Brown</author>
<title>Embedded systems design in the new millennium (panel session).</title>
<pages>338-339</pages>
<year>2000</year>
<crossref>conf/dac/2000</crossref>
<booktitle>DAC</booktitle>
<ee>https://doi.org/10.1145/337292.337434</ee>
<url>db/conf/dac/dac2000.html#NewtonRMSB00</url>
</inproceedings>
```

**Reviewer decision (confirmed in chat): NON_MATCH.**

ACM/Crossref position 4 selects Tudor Brown. DBLP position 4 selects Henry Samueli because Newton appears first. DBLP lists Tudor Brown separately at position 5.

## 18. pair-e9dc86a0323b3de721befbc7edd58a2a

Task: `RESEARCHER_IDENTITY`. **AI suggestion: MATCH.**

Rationale: The DOI and name Henry Samueli agree. The author appears at position 4 in DBLP and position 3 in OpenAlex.

Review check: Compare the name and full roster across the two sources.

### Source A — DBLP

**Henry Samueli**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/dblp/dblp-2026-11-01-sample.xml:336) — `DBLP:conf/dac/NewtonRMSB00#4`, line 336.

Work: Embedded systems design in the new millennium (panel session). (2000). Author position 4.

```xml
<inproceedings mdate="2018-11-06" key="conf/dac/NewtonRMSB00">
<author>A. Richard Newton</author>
<author>Walden C. Rhines</author>
<author>S&uuml;nke Mehrgardt</author>
<author>Henry Samueli</author>
<author>Tudor Brown</author>
<title>Embedded systems design in the new millennium (panel session).</title>
<pages>338-339</pages>
<year>2000</year>
<crossref>conf/dac/2000</crossref>
<booktitle>DAC</booktitle>
<ee>https://doi.org/10.1145/337292.337434</ee>
<url>db/conf/dac/dac2000.html#NewtonRMSB00</url>
</inproceedings>
```

### Source B — OPENALEX

**Henry Samueli**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/openalex/openalex-works-sample.jsonl:1) — `OPENALEX:W2040559498#3`, line 1.

Work: Embedded systems design in the new millennium (panel session) (2000). Author position 3.

```json
{
  "id": "https://openalex.org/W2040559498",
  "doi": "https://doi.org/10.1145/337292.337434",
  "title": "Embedded systems design in the new millennium (panel session)",
  "publication_year": 2000,
  "biblio": {
    "first_page": "338",
    "issue": null,
    "last_page": "339",
    "volume": null
  },
  "authorships": [
    {
      "affiliations": [
        {
          "institution_ids": [],
          "raw_affiliation_string": ""
        }
      ],
      "author": {
        "display_name": "Walden C. Rhines",
        "id": "https://openalex.org/A5110371381",
        "observed_orcids": [],
        "orcid": null
      },
      "author_position": "first",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        ""
      ],
      "raw_author_name": "Walden C. Rhines",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [],
          "raw_affiliation_string": ""
        }
      ],
      "author": {
        "display_name": "Sünke Mehrgardt",
        "id": "https://openalex.org/A5096891158",
        "observed_orcids": [],
        "orcid": null
      },
      "author_position": "middle",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        ""
      ],
      "raw_author_name": "Sünke Mehrgardt",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [],
          "raw_affiliation_string": ""
        }
      ],
      "author": {
        "display_name": "Henry Samueli",
        "id": "https://openalex.org/A5023877407",
        "observed_orcids": [
          "https://orcid.org/0000-0003-3175-3913"
        ],
        "orcid": "https://orcid.org/0000-0003-3175-3913"
      },
      "author_position": "middle",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        ""
      ],
      "raw_author_name": "Henry Samueli",
      "raw_orcid": null
    },
    {
      "affiliations": [
        {
          "institution_ids": [],
          "raw_affiliation_string": ""
        }
      ],
      "author": {
        "display_name": "Tudor Brown",
        "id": "https://openalex.org/A5059613666",
        "observed_orcids": [],
        "orcid": null
      },
      "author_position": "last",
      "countries": [],
      "institutions": [],
      "is_corresponding": false,
      "raw_affiliation_strings": [
        ""
      ],
      "raw_author_name": "Tudor Brown",
      "raw_orcid": null
    }
  ]
}
```

**Reviewer decision (confirmed in chat): MATCH.**


## 19. pair-2e02f1798ec979efac91782e17d3b2e5

Task: `RESEARCHER_IDENTITY`. **AI suggestion: MATCH.**

Rationale: The DOI, fourth author position and nine-author roster agree. DBLP adds the suffix 0006 to Jiawei Liu.

Review check: Only Crossref supplies an ORCID. Check the author position and roster.

### Source A — CROSSREF

**Jiawei Liu**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/crossref/crossref-works-sample.jsonl:2) — `CROSSREF:10.1145/3770743.3803897#4`, line 2.

Work: GEMIR: Graph-Based Joint Modeling of Electromigration and IR Drop for Power Grid (2026). Author position 4.

```json
{
  "DOI": "10.1145/3770743.3803897",
  "title": [
    "GEMIR: Graph-Based Joint Modeling of Electromigration and IR Drop for Power Grid"
  ],
  "published": {
    "date-parts": [
      [
        2026,
        7,
        26
      ]
    ]
  },
  "page": "1-7",
  "author": [
    {
      "ORCID": "https://orcid.org/0009-0006-5450-4951",
      "affiliation": [
        {
          "name": "Beijing University of Posts and Telecommunications, Beijing, Beijing, China"
        }
      ],
      "authenticated-orcid": false,
      "family": "Guo",
      "given": "Feng",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "first"
    },
    {
      "ORCID": "https://orcid.org/0009-0007-0318-0907",
      "affiliation": [
        {
          "name": "Beijing University of Posts and Telecommunications, Beijing, Beijing, China"
        }
      ],
      "authenticated-orcid": false,
      "family": "Xi",
      "given": "Yueyue",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "ORCID": "https://orcid.org/0009-0001-6027-4842",
      "affiliation": [
        {
          "name": "Beijing University of Posts and Telecommunications, Beijing, Beijing, China"
        }
      ],
      "authenticated-orcid": false,
      "family": "Jia",
      "given": "Jingyu",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "ORCID": "https://orcid.org/0000-0003-2437-0455",
      "affiliation": [
        {
          "name": "Beijing University of Posts and Telecommunications, Beijing, Beijing, China"
        }
      ],
      "authenticated-orcid": false,
      "family": "Liu",
      "given": "Jiawei",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "ORCID": "https://orcid.org/0000-0001-5349-1825",
      "affiliation": [
        {
          "name": "The Department of Computer Science and Engineering, The Chinese University of Hong Kong, Hong Kong, Hong Kong, China"
        }
      ],
      "authenticated-orcid": false,
      "family": "Hou",
      "given": "Tianshu",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "ORCID": "https://orcid.org/0000-0002-0726-0468",
      "affiliation": [
        {
          "name": "The Chinese University of Hong Kong, Hong Kong, Hong Kong, China"
        }
      ],
      "authenticated-orcid": false,
      "family": "Ye",
      "given": "Yuyang",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "ORCID": "https://orcid.org/0000-0002-1581-3536",
      "affiliation": [
        {
          "name": "Beijing University of Posts and Telecommunications, Beijing, Beijing, China"
        }
      ],
      "authenticated-orcid": false,
      "family": "Zhai",
      "given": "Jianwang",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "ORCID": "https://orcid.org/0000-0003-0502-8523",
      "affiliation": [
        {
          "name": "Beijing University of Posts and Telecommunications, Beijing, Beijing, China"
        }
      ],
      "authenticated-orcid": false,
      "family": "Zhao",
      "given": "Kang",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "ORCID": "https://orcid.org/0000-0002-3734-0266",
      "affiliation": [
        {
          "name": "School of Computer Science, Beijing University of Posts and Telecommunications, Beijing, Beijing, China"
        }
      ],
      "authenticated-orcid": false,
      "family": "Shi",
      "given": "Chuan",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    }
  ],
  "chair": null,
  "relation": {},
  "update-to": null,
  "updated-by": null
}
```

### Source B — DBLP

**Jiawei Liu 0006**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/dblp/dblp-2026-11-01-sample.xml:360) — `DBLP:conf/dac/GuoXJLHYZZS26#4`, line 360.

Work: GEMIR: Graph-Based Joint Modeling of Electromigration and IR Drop for Power Grid. (2026). Author position 4.

```xml
<inproceedings mdate="2026-10-31" key="conf/dac/GuoXJLHYZZS26">
<author>Feng Guo</author>
<author>Yueyue Xi</author>
<author>Jingyu Jia</author>
<author>Jiawei Liu 0006</author>
<author>Tianshu Hou</author>
<author>Yuyang Ye 0001</author>
<author>Jianwang Zhai</author>
<author>Kang Zhao</author>
<author>Chuan Shi 0001</author>
<title>GEMIR: Graph-Based Joint Modeling of Electromigration and IR Drop for Power Grid.</title>
<pages>136:1-136:7</pages>
<year>2026</year>
<booktitle>DAC</booktitle>
<ee>https://doi.org/10.1145/3770743.3803897</ee>
<crossref>conf/dac/2026</crossref>
<url>db/conf/dac/dac2026.html#GuoXJLHYZZS26</url>
</inproceedings>
```

**Reviewer decision (confirmed in chat): MATCH.**


## 20. pair-0de1830df91a77d9fd2d43aa7474bdee

Task: `RESEARCHER_IDENTITY`. **AI suggestion: MATCH.**

Rationale: The DOI, ORCID, second author position and coauthors agree. DBLP adds the suffix 0005 to Fangzhou Liu.

Review check: Check the ORCID in both sources.

### Source A — CROSSREF

**Fangzhou Liu**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/crossref/crossref-works-sample.jsonl:17) — `CROSSREF:10.1145/3649329.3656243#2`, line 17.

Work: Lesyn: Placement-aware Logic Resynthesis for Non-Integer Multiple-Cell-Height Designs (2024). Author position 2.

```json
{
  "DOI": "10.1145/3649329.3656243",
  "title": [
    "Lesyn: Placement-aware Logic Resynthesis for Non-Integer Multiple-Cell-Height Designs"
  ],
  "published": {
    "date-parts": [
      [
        2024,
        6,
        23
      ]
    ]
  },
  "page": "1-6",
  "author": [
    {
      "ORCID": "https://orcid.org/0000-0002-1322-5642",
      "affiliation": [
        {
          "name": "The Chinese University of Hong Kong, Hong Kong, Hong Kong, Hong Kong Special Administrative Region of China"
        }
      ],
      "authenticated-orcid": false,
      "family": "Pu",
      "given": "Yuan",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "first"
    },
    {
      "ORCID": "https://orcid.org/0009-0008-9370-4504",
      "affiliation": [
        {
          "name": "The Chinese University of Hong Kong, Hong Kong, Hong Kong, China"
        }
      ],
      "authenticated-orcid": false,
      "family": "Liu",
      "given": "Fangzhou",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "ORCID": "https://orcid.org/0009-0007-7835-3024",
      "affiliation": [
        {
          "name": "The Chinese University of Hong Kong, Hong Kong, Hong Kong, Hong Kong Special Administrative Region of China"
        }
      ],
      "authenticated-orcid": false,
      "family": "Zhang",
      "given": "Yu",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "ORCID": "https://orcid.org/0009-0009-4909-6588",
      "affiliation": [
        {
          "name": "The Chinese University of Hong Kong, Hong Kong, Hong Kong, Hong Kong Special Administrative Region of China"
        }
      ],
      "authenticated-orcid": false,
      "family": "He",
      "given": "Zhuolun",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "ORCID": "https://orcid.org/0000-0002-0977-2774",
      "affiliation": [
        {
          "name": "Peking University, Beijing, Beijing, China"
        }
      ],
      "authenticated-orcid": false,
      "family": "Lin",
      "given": "Yibo",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "ORCID": "https://orcid.org/0009-0006-1057-1319",
      "affiliation": [
        {
          "name": "Siemens Digital Industries Software, Wilsonville, Oregon, United States of America"
        }
      ],
      "authenticated-orcid": false,
      "family": "Chao",
      "given": "Kai-Yuan",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    },
    {
      "ORCID": "https://orcid.org/0000-0001-6406-4810",
      "affiliation": [
        {
          "name": "The Chinese University of Hong Kong, Shatin, N/A, Hong Kong Special Administrative Region of China"
        }
      ],
      "authenticated-orcid": false,
      "family": "Yu",
      "given": "Bei",
      "role": [
        {
          "role": "author",
          "vocabulary": "crossref"
        }
      ],
      "sequence": "additional"
    }
  ],
  "chair": null,
  "relation": {},
  "update-to": null,
  "updated-by": null
}
```

### Source B — DBLP

**Fangzhou Liu 0005**

[Archived record](/Users/ktran/Documents/GitHub/ScholarChain1/datasets/samples/dblp/dblp-2026-11-01-sample.xml:558) — `DBLP:conf/dac/PuL0HLC024#2`, line 558.

Work: Lesyn: Placement-aware Logic Resynthesis for Non-Integer Multiple-Cell-Height Designs. (2024). Author position 2.

```xml
<inproceedings mdate="2026-07-10" key="conf/dac/PuL0HLC024">
<author orcid="0000-0002-1322-5642">Yuan Pu 0001</author>
<author orcid="0009-0008-9370-4504">Fangzhou Liu 0005</author>
<author orcid="0009-0007-7835-3024">Yu Zhang 0189</author>
<author orcid="0009-0009-4909-6588">Zhuolun He</author>
<author orcid="0000-0002-0977-2774">Yibo Lin</author>
<author orcid="0009-0006-1057-1319">Kai-Yuan Chao</author>
<author orcid="0000-0001-6406-4810">Bei Yu 0001</author>
<title>Lesyn: Placement-aware Logic Resynthesis for Non-Integer Multiple-Cell-Height Designs.</title>
<pages>116:1-116:6</pages>
<year>2024</year>
<booktitle>DAC</booktitle>
<ee>https://doi.org/10.1145/3649329.3656243</ee>
<crossref>conf/dac/2024</crossref>
<url>db/conf/dac/dac2024.html#PuL0HLC024</url>
</inproceedings>
```

**Reviewer decision (confirmed in chat): MATCH.**

## 129. pair-695f7a60ca538c0055b48dc04be14c8d

**Reviewer decision (confirmed in chat): MATCH.**

Both records identify Sünke Mehrgardt on the panel with DOI 10.1145/337292.337434. ACM/Crossref lists Sünke second and records Newton separately as chair. DBLP puts Newton first and lists Sünke third.

