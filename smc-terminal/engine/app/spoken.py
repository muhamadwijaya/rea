"""Text as a voice should say it: numbers, money, percentages, times, ratios and chart timeframes written out as words,
in Indonesian or English, so that "5.000" is read "lima ribu" (never "lima titik nol nol nol"), "$50" "lima puluh
dolar" and "5M" "lima menit".

One owner for every voice of the app: JARVIS reading the news assistant's text (Gemini Live), the Android voice and the
desktop voices (voice.normalize). Number formats follow the text's language: in Indonesian "." groups thousands and ","
is the decimal comma (5.000 = five thousand, 1,25 = one point two five); in English the other way round. A dot or comma
followed by anything other than three digits is always a decimal point (1.0850 is a price), and a number written with
both marks takes the last one as the decimal point (2,345.60 / 2.345,60)."""

from __future__ import annotations

import re

_ID_DIGITS = ("nol", "satu", "dua", "tiga", "empat", "lima", "enam", "tujuh", "delapan", "sembilan")
_EN_SMALL = ("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
             "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
_EN_TENS = ("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
_ID_SCALES = ((10 ** 12, "triliun"), (10 ** 9, "miliar"), (10 ** 6, "juta"), (1000, "ribu"))
_EN_SCALES = ((10 ** 12, "trillion"), (10 ** 9, "billion"), (10 ** 6, "million"), (1000, "thousand"))
MONTHS = {"id": ("Januari", "Februari", "Maret", "April", "Mei", "Juni", "Juli", "Agustus", "September", "Oktober",
                 "November", "Desember"),
          "en": ("January", "February", "March", "April", "May", "June", "July", "August", "September", "October",
                 "November", "December")}


def _id_small(n: int) -> str:
    """0 < n < 1000 in Indonesian."""
    words = []
    hundreds, rest = divmod(n, 100)
    if hundreds:
        words.append("seratus" if hundreds == 1 else f"{_ID_DIGITS[hundreds]} ratus")
    if rest >= 20:
        tens, ones = divmod(rest, 10)
        words.append(f"{_ID_DIGITS[tens]} puluh" + (f" {_ID_DIGITS[ones]}" if ones else ""))
    elif rest >= 12:
        words.append(f"{_ID_DIGITS[rest - 10]} belas")
    elif rest == 11:
        words.append("sebelas")
    elif rest == 10:
        words.append("sepuluh")
    elif rest:
        words.append(_ID_DIGITS[rest])
    return " ".join(words)


def _en_small(n: int) -> str:
    """0 < n < 1000 in English."""
    words = []
    hundreds, rest = divmod(n, 100)
    if hundreds:
        words.append(f"{_EN_SMALL[hundreds]} hundred")
    if rest >= 20:
        tens, ones = divmod(rest, 10)
        words.append(_EN_TENS[tens] + (f"-{_EN_SMALL[ones]}" if ones else ""))
    elif rest:
        words.append(_EN_SMALL[rest])
    return " ".join(words)


def integer(n: int, lang: str = "id") -> str:
    """A whole number in words: 5000 → "lima ribu" / "five thousand"; 1000 → "seribu"."""
    if n < 0:
        return ("minus " if lang == "id" else "minus ") + integer(-n, lang)
    if n == 0:
        return "nol" if lang == "id" else "zero"
    words = []
    for value, name in (_ID_SCALES if lang == "id" else _EN_SCALES):
        count, n = divmod(n, value)
        if count:
            if lang == "id" and value == 1000 and count == 1:
                words.append("seribu")
            else:
                words.append(f"{integer(count, lang)} {name}")
    if n:
        words.append(_id_small(n) if lang == "id" else _en_small(n))
    return " ".join(words)


def digits(text: str, lang: str = "id") -> str:
    """Digits one by one (after a decimal comma): "0850" → "nol delapan lima nol"."""
    names = _ID_DIGITS if lang == "id" else _EN_SMALL
    return " ".join(names[int(c)] for c in text if c.isdigit())


def parse(text: str, lang: str = "id") -> tuple[int, str] | None:
    """(whole part, decimal digits) of a number written with "." and "," marks in the text's language."""
    if text.isdigit():
        return int(text), ""
    dots, commas = text.count("."), text.count(",")
    if dots and commas:  # both marks: the last one is the decimal point (2,345.60 / 2.345,60)
        point = "." if text.rfind(".") > text.rfind(",") else ","
        whole, frac = text.rsplit(point, 1)
        whole = whole.replace("," if point == "." else ".", "")
        return (int(whole), frac) if whole.isdigit() and frac.isdigit() else None
    mark = "." if dots else ","
    groups = text.split(mark)
    if not all(g.isdigit() for g in groups):
        return None
    if len(groups) > 2:  # 1.250.000 / 1,250,000
        return (int("".join(groups)), "") if all(len(g) == 3 for g in groups[1:]) and len(groups[0]) <= 3 else None
    whole, frac = groups
    if lang == "id":  # 5.000 groups thousands; 16,200 (two or more digits before) is the English way of writing it
        thousands = mark == "." or len(whole) >= 2
    else:
        thousands = mark == ","
    if thousands and len(frac) == 3 and whole != "0" and len(whole) <= 3:
        return int(whole + frac), ""
    return int(whole), frac


def number(text: str, lang: str = "id") -> str | None:
    """A written number in words: "5.000" → "lima ribu", "1,0850" → "satu koma nol delapan lima nol"."""
    parsed = parse(text, lang)
    if parsed is None:
        return None
    whole, frac = parsed
    words = integer(whole, lang)
    if frac:
        words += (" koma " if lang == "id" else " point ") + digits(frac, lang)
    return words


# --- the patterns, most specific first; every stage turns its digits into words, so later stages never see them again

NUM = r"\d+(?:[.,]\d+)*"
_EDGE = r"(?<![\w.,])"     # not inside a word or another number (v3.21, US10Y, 1.2.3)
_END = r"(?![\w])"
_TZ = r"(?:WIB|WITA|WIT|UTC|GMT|ET|EST|EDT|CET|BST|JST)"

# currency marks before or after a number, and what they are called in each language
_CURRENCY = {
    "rp": ("rupiah", "rupiah"), "idr": ("rupiah", "rupiah"), "us$": ("dolar AS", "US dollars"),
    "usd": ("dolar AS", "US dollars"), "$": ("dolar", "dollars"), "s$": ("dolar Singapura", "Singapore dollars"),
    "sgd": ("dolar Singapura", "Singapore dollars"), "a$": ("dolar Australia", "Australian dollars"),
    "aud": ("dolar Australia", "Australian dollars"), "hk$": ("dolar Hong Kong", "Hong Kong dollars"),
    "c$": ("dolar Kanada", "Canadian dollars"), "cad": ("dolar Kanada", "Canadian dollars"),
    "€": ("euro", "euros"), "eur": ("euro", "euros"), "£": ("pound sterling", "pounds"), "gbp": ("pound sterling", "pounds"),
    "¥": ("yen", "yen"), "jpy": ("yen", "yen"), "chf": ("franc Swiss", "Swiss francs"),
    "dolar": ("dolar", "dollars"), "dollar": ("dolar", "dollars"), "dollars": ("dolar", "dollars"),
    "rupiah": ("rupiah", "rupiah"), "euro": ("euro", "euros"), "yen": ("yen", "yen"),
}
_PRE = r"(?<![A-Za-z/])(?P<cur>US\$|S\$|A\$|HK\$|C\$|Rp\.?|IDR|USD|EUR|GBP|JPY|AUD|CAD|SGD|CHF|\$|€|£|¥)\s?"  # not EURUSD, USD/IDR
_POST = r"\s?(?P<cur2>USD|IDR|EUR|GBP|JPY|AUD|CAD|SGD|CHF|dolar|dollars?|rupiah|euro|yen)\b"
# amounts written short: 5rb, 10jt, 2,5M (Rp: miliar; $: million), 3B, 1T, 100K
_SCALE = r"(?P<scale>\s?(?:rb|ribu|jt|juta|miliar|triliun|thousand|million|billion|trillion|K|k|M|m|mn|bn|B|b|T|tn)\b)?"
_SCALE_WORDS = {
    "rb": 1000, "ribu": 1000, "k": 1000, "thousand": 1000, "jt": 10 ** 6, "juta": 10 ** 6, "mn": 10 ** 6,
    "million": 10 ** 6, "miliar": 10 ** 9, "bn": 10 ** 9, "b": 10 ** 9, "billion": 10 ** 9, "triliun": 10 ** 12,
    "tn": 10 ** 12, "t": 10 ** 12, "trillion": 10 ** 12,
}
_SCALE_NAMES = {1000: ("ribu", "thousand"), 10 ** 6: ("juta", "million"), 10 ** 9: ("miliar", "billion"),
                10 ** 12: ("triliun", "trillion")}

# chart timeframes: 5M / 15m / 1H / 4H / 1D / 1W / 1MN and MetaTrader's M15 / H4 / D1 / W1 / MN1
_TF_UNITS = {"m": ("menit", "minute"), "h": ("jam", "hour"), "d": ("hari", "day"), "w": ("minggu", "week"),
             "mn": ("bulan", "month"), "mo": ("bulan", "month")}
_TF_MINUTES = {1, 2, 3, 4, 5, 6, 10, 12, 15, 20, 30, 45}  # "5M" is a timeframe; "250M" is an amount
_MT_FRAMES = {"m": {1, 5, 15, 30}, "h": {1, 4}, "d": {1}, "w": {1}, "mn": {1}}  # M15, H4, D1 (not the money supply M2)
_RATIO_WORDS = re.compile(r"(leverage|rasio|ratio|\brr|r:r|risk|reward|banding)\W*$", re.I)


def _scale_value(scale: str, currency: str | None, lang: str) -> int | None:
    s = scale.strip()
    if not s:
        return None
    if s in ("M", "m"):  # Rp 2,5M = 2,5 miliar; $5M = 5 million
        return 10 ** 9 if (currency or "").lower().rstrip(".") in ("rp", "idr") or (lang == "id" and not currency) else 10 ** 6
    return _SCALE_WORDS.get(s.lower())


def _amount(num: str, scale: int | None, lang: str, money: bool = False) -> str | None:
    parsed = parse(num, lang)
    if parsed and money and parsed[1].rstrip("0") != parsed[1]:  # an amount: 25,50 is said "dua puluh lima koma lima"
        whole, frac = parsed[0], parsed[1].rstrip("0")
        words = integer(whole, lang) + ((" koma " if lang == "id" else " point ") + digits(frac, lang) if frac else "")
    else:
        words = number(num, lang)
    if words is None:
        return None
    if scale:
        words += " " + _SCALE_NAMES[scale][0 if lang == "id" else 1]
    return words


def _money(m: re.Match, lang: str) -> str:
    cur = m.group("cur") if "cur" in m.re.groupindex else None
    cur2 = m.group("cur2") if "cur2" in m.re.groupindex else None
    name = _CURRENCY.get((cur or cur2 or "").lower().rstrip("."))
    words = _amount(m.group("num"), _scale_value(m.group("scale") or "", cur or cur2, lang), lang, money=True)
    if words is None or name is None:
        return m.group(0)
    sign = m.group("sign") or ""
    lead = {"-": "minus ", "−": "minus ", "+": "plus "}.get(sign, "")
    return f"{lead}{words} {name[0 if lang == 'id' else 1]}"


def _timeframe(count: int, unit: str, lang: str) -> str:
    name = _TF_UNITS[unit.lower()][0 if lang == "id" else 1]  # English as traders say it: "the five minute (chart)"
    return f"{integer(count, lang)} {name}"


def _time(h: int, mm: int, lang: str, said_before: bool) -> str:
    if lang == "id":
        words = ("" if said_before else "pukul ") + integer(h, "id")
        if mm:
            words += (" lewat " + integer(mm, "id")) if mm < 10 else " " + integer(mm, "id")
        return words
    if not mm:
        return f"{integer(h, 'en')} o'clock" if not said_before else integer(h, "en")
    return f"{integer(h, 'en')} {'oh ' + integer(mm, 'en') if mm < 10 else integer(mm, 'en')}"


def _ordinal(n: int, lang: str) -> str:
    if lang == "id":
        return "pertama" if n == 1 else "ke" + integer(n, "id")
    special = {1: "first", 2: "second", 3: "third", 5: "fifth", 8: "eighth", 9: "ninth", 12: "twelfth"}
    if n in special:
        return special[n]
    words = integer(n, "en")
    if words.endswith("y"):
        return words[:-1] + "ieth"
    last = words.rsplit("-", 1)
    if len(last) == 2 and int(n % 10) in special:
        return f"{last[0]}-{special[n % 10]}"
    return words + "th"


def spoken(text: str, lang: str = "id") -> str:
    """The text with every number, amount, percentage, time, ratio and timeframe written as the words a voice says."""
    lang = "en" if lang == "en" else "id"
    t = re.sub(r"(?<=\d),-", "", str(text or ""))  # Rp 5.000,-
    say = lambda s: number(s, lang) or s  # noqa: E731

    # dates: 2026-11-30 → 30 November 2026 (as words)
    def iso(m):
        y, mo, d = int(m.group(1)), int(m.group(2)), int(m.group(3))
        if not 1 <= mo <= 12 or not 1 <= d <= 31:
            return m.group(0)
        month = MONTHS[lang][mo - 1]
        return f"{integer(d, lang)} {month} {integer(y, lang)}" if lang == "id" else f"{month} {_ordinal(d, 'en')}, {integer(y, 'en')}"
    t = re.sub(_EDGE + r"(\d{4})-(\d{2})-(\d{2})" + _END, iso, t)

    def dmy(m):  # 30/11/2026, 30-11-2026 (English: 11/30/2026 when the first part cannot be a month)
        a, b, y = int(m.group(1)), int(m.group(2)), int(m.group(3))
        d, mo = (b, a) if lang == "en" and a <= 12 < b else (a, b)
        if not 1 <= mo <= 12 or not 1 <= d <= 31:
            return m.group(0)
        month = MONTHS[lang][mo - 1]
        return f"{integer(d, lang)} {month} {integer(y, lang)}" if lang == "id" else f"{month} {_ordinal(d, 'en')}, {integer(y, 'en')}"
    t = re.sub(_EDGE + r"(\d{1,2})[/-](\d{1,2})[/-](\d{4})" + _END, dmy, t)

    # ranges between numbers: 5-10, 1.0850–1.0900, 07:00–10:30 → "lima sampai sepuluh"
    t = re.sub(r"(?<=\d)\s?[–—-]\s?(?=[+$€£¥]?\d)", " sampai " if lang == "id" else " to ", t)

    # times: 07:00, 10:30 UTC, pukul 07.00, 13.30 WIB (a dot only next to "pukul"/"jam" or a time zone)
    def clock(m):
        h, mm = int(m.group("h")), int(m.group("mm"))
        before = m.string[max(0, m.start() - 14):m.start()]
        if h > 24 or mm > 59 or _RATIO_WORDS.search(before):  # leverage 1:20, R:R 1:30 are ratios
            return m.group(0)
        return _time(h, mm, lang, bool(re.search(r"(pukul|jam|at)\s*$", before.lower())))
    t = re.sub(_EDGE + r"(?P<h>[01]?\d|2[0-4]):(?P<mm>[0-5]\d)" + _END, clock, t)
    t = re.sub(r"(?<=pukul )(?P<h>[01]?\d|2[0-4])[.](?P<mm>[0-5]\d)" + _END, clock, t, flags=re.I)
    t = re.sub(_EDGE + r"(?P<h>[01]?\d|2[0-4])[.](?P<mm>[0-5]\d)(?=\s?" + _TZ + r"\b)", clock, t)
    # pukul 07.00 sampai 10.00: the second time of a range said after "pukul"
    t = re.sub(r"(?<=pukul )(?P<a>[a-z ]+?) sampai (?P<h>[01]?\d|2[0-4])[.](?P<mm>[0-5]\d)" + _END,
               lambda m: f"{m.group('a')} sampai {clock(m)}", t)

    # ratios and risk-reward: 1:2, 1:500
    t = re.sub(_EDGE + r"(\d+):(\d+)" + _END,
               lambda m: f"{integer(int(m.group(1)), lang)} {'banding' if lang == 'id' else 'to'} {integer(int(m.group(2)), lang)}", t)

    # money with the currency in front (Rp 5.000, $50, US$2,5 jt, €10M, Rp2,5T) or behind (50 USD, 50 dollar)
    t = re.sub(r"(?P<sign>[+\-−])?" + _PRE + r"(?P<num>" + NUM + r")" + _SCALE + _END, lambda m: _money(m, lang), t)
    t = re.sub(_EDGE + r"(?P<sign>[+\-−])?(?P<num>" + NUM + r")" + _SCALE + _POST, lambda m: _money(m, lang), t)

    # percentages and basis points
    def percent(m):
        words = number(m.group("num"), lang)
        if words is None:
            return m.group(0)
        lead = {"-": "minus ", "−": "minus ", "+": "plus ", "±": "plus minus "}.get(m.group("sign") or "", "")
        return f"{lead}{words} {'persen' if lang == 'id' else 'percent'}"
    t = re.sub(r"(?P<sign>(?<![\w])[+\-−±])?" + _EDGE + r"(?P<num>" + NUM + r")\s?%", percent, t)
    t = re.sub(_EDGE + r"(?P<num>" + NUM + r")\s?bps\b",
               lambda m: f"{say(m.group('num'))} {'basis poin' if lang == 'id' else 'basis points'}", t)

    # timeframes: 5M, 15m, 1H, 4h, 1D, 1W, 1MN; M15, H4, D1, W1, MN1 (a large "250M" stays an amount below)
    def frame(m):
        count, unit = int(m.group("n")), m.group("u")
        if unit.lower() == "m" and count not in _TF_MINUTES:
            return m.group(0)
        return _timeframe(count, unit, lang)

    def mt_frame(m):
        count, unit = int(m.group("n")), m.group("u").lower()
        return _timeframe(count, unit, lang) if count in _MT_FRAMES[unit] else m.group(0)
    t = re.sub(_EDGE + r"(?P<n>\d{1,3})(?P<u>MN|Mo|M|m|H|h|D|d|W|w)" + _END, frame, t)
    t = re.sub(r"(?<![\w])(?P<u>MN|M|H|D|W)(?P<n>\d{1,2})" + _END, mt_frame, t)

    # numbered levels: TP1, TP2, S1, R2 (pivots) → "TP satu"
    t = re.sub(r"(?<![\w])(?P<label>TP|SL|S|R)(?P<n>\d{1,2})" + _END,
               lambda m: f"{m.group('label')} {integer(int(m.group('n')), lang)}", t)

    # amounts written short without a currency: 5rb, 10jt, 2,5 juta, 100K, 3B, 250M
    def short(m):
        scale = _scale_value(m.group("scale") or "", None, lang)
        words = _amount(m.group("num"), scale, lang)
        return words if words and scale else m.group(0)
    t = re.sub(_EDGE + r"(?P<num>" + NUM + r")(?P<scale>\s?(?:rb|jt|K|k|M|mn|bn|B|T|tn)\b)", short, t)

    # scores and parts: 72/100 → "tujuh puluh dua dari seratus"
    t = re.sub(_EDGE + r"(?P<a>\d+)\s?/\s?(?P<b>\d+)" + _END,
               lambda m: f"{integer(int(m.group('a')), lang)} {'dari' if lang == 'id' else 'out of'} {integer(int(m.group('b')), lang)}", t)

    # multiples: 2x, 3X
    t = re.sub(_EDGE + r"(?P<num>" + NUM + r")[xX]" + _END, lambda m: f"{say(m.group('num'))} {'kali' if lang == 'id' else 'times'}", t)

    # ordinals and quarters: ke-3 → ketiga, 3rd → third, Q3 → kuartal ketiga
    if lang == "id":
        t = re.sub(r"\bke-(\d{1,3})\b", lambda m: _ordinal(int(m.group(1)), "id"), t)
        t = re.sub(r"(?<![\w])(kuartal\s+)?Q([1-4])" + _END, lambda m: "kuartal " + _ordinal(int(m.group(2)), "id"), t)
    else:
        t = re.sub(_EDGE + r"(\d{1,3})(?:st|nd|rd|th)" + _END, lambda m: _ordinal(int(m.group(1)), "en"), t)
        t = re.sub(r"(?<![\w])Q([1-4])" + _END, lambda m: _ordinal(int(m.group(1)), "en") + " quarter", t)

    # every other number, with its sign: -0,5 → minus nol koma lima; +1,2 → plus satu koma dua
    def plain(m):
        words = number(m.group("num"), lang)
        if words is None:
            return m.group(0)
        lead = {"-": "minus ", "−": "minus ", "+": "plus ", "±": "plus minus "}.get(m.group("sign") or "", "")
        glued = m.end() < len(m.string) and m.string[m.end()].isalpha()
        return lead + words + (" " if glued else "")
    t = re.sub(r"(?P<sign>(?<![\w])[+\-−±])?" + _EDGE + r"(?P<num>" + NUM + r")" + r"(?![\d])", plain, t)

    # symbols a voice would spell
    t = re.sub(r"\s&\s", " dan " if lang == "id" else " and ", t)
    t = re.sub(r"(?<=[A-Z]{3})/(?=[A-Z]{3}\b)", " ", t)  # EUR/USD → EUR USD
    t = re.sub(r"(?<![\w])[~≈](?=\s?\w)", "sekitar " if lang == "id" else "about ", t)
    return re.sub(r"[ \t]{2,}", " ", t).strip()
