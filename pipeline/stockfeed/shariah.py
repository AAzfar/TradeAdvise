"""Shariah screening for the feed.

US: business-activity screen on the GICS sector / sub-industry, using the same keywords as the app's
ShariahBusinessScreen. Passing it means "not excluded by business activity"; the financial ratios
are not checked, so the status stays UNVERIFIED.

Bursa: the SC Malaysia SAC list is authoritative and exhaustive for Bursa. When
data/bursa_shariah.csv holds it, listed counters are SHARIAH_COMPLIANT and every other counter is
NON_SHARIAH. Until the CSV is filled in, a business-activity fallback removes the clear cases
(conventional banks, insurers, brewers, tobacco, gaming) and the rest stay UNVERIFIED.
"""
from __future__ import annotations

import csv
import re
from dataclasses import dataclass, field
from pathlib import Path
from typing import Optional

COMPLIANT = "SHARIAH_COMPLIANT"
NON_SHARIAH = "NON_SHARIAH"
UNVERIFIED = "UNVERIFIED"

RATIOS_PENDING = "Industry screen OK · ratios unchecked"

_EXCLUDED_ACTIVITIES = [
    ("bank", "Conventional banking"),
    ("insurance", "Conventional insurance"),
    ("reinsurance", "Conventional insurance"),
    ("mortgage", "Interest-based mortgage finance"),
    ("consumer finance", "Interest-based lending"),
    ("tobacco", "Tobacco"),
    ("brewer", "Alcohol"),
    ("wineries", "Alcohol"),
    ("distiller", "Alcohol"),
    ("gambling", "Gambling"),
    ("casino", "Gambling"),
]


def classify_us(sector: Optional[str], industry: Optional[str]) -> tuple[str, str]:
    text = " ".join(x for x in (industry, sector) if x).lower()
    for keyword, reason in _EXCLUDED_ACTIVITIES:
        if keyword in text:
            return NON_SHARIAH, f"Non-Shariah ({reason})"
    return UNVERIFIED, RATIOS_PENDING


# ---------------------------------------------------------------- Bursa

# Fallback used only while the SC list CSV is empty. Codes are Bursa stock codes of counters whose
# core business is excluded; names catch the rest by keyword.
_BURSA_KNOWN_EXCLUDED = {
    "1155": "Conventional banking",  # Maybank
    "1295": "Conventional banking",  # Public Bank
    "1023": "Conventional banking",  # CIMB
    "5819": "Conventional banking",  # Hong Leong Bank
    "1082": "Conventional banking",  # Hong Leong Financial Group
    "1066": "Conventional banking",  # RHB Bank
    "1015": "Conventional banking",  # AMMB
    "2488": "Conventional banking",  # Alliance Bank
    "5185": "Conventional banking",  # Affin Bank
    "3182": "Gambling",  # Genting
    "4715": "Gambling",  # Genting Malaysia
    "3859": "Gambling",  # Magnum
    "1562": "Gambling",  # Sports Toto
    "2836": "Alcohol",  # Carlsberg Brewery
    "3255": "Alcohol",  # Heineken Malaysia
    "4162": "Tobacco",  # BAT Malaysia
}
_BURSA_NAME_KEYWORDS = [
    ("brewer", "Alcohol"),
    ("tobacco", "Tobacco"),
    ("genting", "Gambling"),
    ("toto", "Gambling"),
    ("casino", "Gambling"),
    ("gaming", "Gambling"),
    ("insurance", "Conventional insurance"),
    ("assurance", "Conventional insurance"),
]

_NAME_NOISE = re.compile(r"\b(BERHAD|BHD|HOLDINGS?|HLDGS?|GROUP|GRP|CORPORATION|CORP|COMPANY|CO|LIMITED|LTD|MALAYSIA|\(M\))\b")


def normalize_name(name: str) -> str:
    """'AEON Co. (M) Bhd' and 'AEON CO. (M) BERHAD' both become 'AEON'."""
    text = name.upper().replace("(M)", " ").replace("&", " AND ")
    text = re.sub(r"[^A-Z0-9 ]", " ", text)
    text = _NAME_NOISE.sub(" ", text)
    return " ".join(text.split())


@dataclass
class ScList:
    """The SC SAC list as loaded from CSV. Empty means not provided."""

    as_of: Optional[str] = None
    codes: set[str] = field(default_factory=set)
    names: set[str] = field(default_factory=set)

    @property
    def loaded(self) -> bool:
        return bool(self.codes or self.names)

    def contains(self, code: str, names: list[str]) -> bool:
        if code in self.codes:
            return True
        return any(normalize_name(n) in self.names for n in names if n)


def load_sc_list(path: Path) -> ScList:
    """CSV columns: code,name (either may be blank). A `# as_of: 2026-11` comment line dates it."""
    sc = ScList()
    if not path.exists():
        return sc
    rows = []
    with path.open(encoding="utf-8") as f:
        for line in f:
            stripped = line.strip()
            if stripped.startswith("#"):
                m = re.match(r"#\s*as_of\s*:\s*(\S+)", stripped)
                if m:
                    sc.as_of = m.group(1)
                continue
            if stripped:
                rows.append(line)
    for row in csv.DictReader(rows):
        code = (row.get("code") or "").strip().upper()
        name = (row.get("name") or "").strip()
        if code:
            sc.codes.add(code)
        if name:
            sc.names.add(normalize_name(name))
    return sc


def load_sc_lists(main: Path, *extras: Path) -> ScList:
    """The SAC share list plus hand-kept extras (Islamic REITs, business trusts). Extras only add
    rows; the edition date comes from the main list, and an empty main list stays 'not loaded'."""
    sc = load_sc_list(main)
    if not sc.loaded:
        return sc
    for path in extras:
        extra = load_sc_list(path)
        sc.codes |= extra.codes
        sc.names |= extra.names
    return sc


def bursa_code(ticker: str) -> str:
    """'1155.KL' -> '1155'."""
    return ticker.upper().removesuffix(".KL")


def classify_bursa(ticker: str, names: list[str], sc: ScList) -> tuple[str, str]:
    code = bursa_code(ticker)
    if sc.loaded:
        when = f" ({sc.as_of})" if sc.as_of else ""
        if sc.contains(code, names):
            return COMPLIANT, f"SC SAC list{when}"
        return NON_SHARIAH, f"Not on SC SAC list{when}"

    if code in _BURSA_KNOWN_EXCLUDED:
        return NON_SHARIAH, f"Non-Shariah ({_BURSA_KNOWN_EXCLUDED[code]})"
    text = " ".join(n for n in names if n).lower()
    if "bank" in text and "islam" not in text:
        return NON_SHARIAH, "Non-Shariah (Conventional banking)"
    for keyword, reason in _BURSA_NAME_KEYWORDS:
        if keyword in text:
            return NON_SHARIAH, f"Non-Shariah ({reason})"
    return UNVERIFIED, "SC list not loaded · business screen only"
