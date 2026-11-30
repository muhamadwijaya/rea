"""Text as a voice says it (app.spoken): numbers, money, percentages, times and chart timeframes as words, so JARVIS
and the app's voices never read "5.000" as "lima titik nol nol nol" or "5M" as "lima M"."""

import re

import pytest

from app import spoken, voice
from app.spoken import spoken as say


@pytest.mark.parametrize("text,expected", [
    ("5.000", "lima ribu"),                                  # the user's examples
    ("50 dollar", "lima puluh dolar"),
    ("5M", "lima menit"),
    ("1D", "satu hari"),
    ("15M 1H 4H 1W 1MN", "lima belas menit satu jam empat jam satu minggu satu bulan"),
    ("M15 H4 D1 W1", "lima belas menit empat jam satu hari satu minggu"),
    ("Rp 18.150", "delapan belas ribu seratus lima puluh rupiah"),
    ("Rp5.000,-", "lima ribu rupiah"),
    ("US$5", "lima dolar AS"),
    ("$2.345,60", "dua ribu tiga ratus empat puluh lima koma enam dolar"),
    ("1.250.000", "satu juta dua ratus lima puluh ribu"),
    ("1.000", "seribu"),
    ("1,0850", "satu koma nol delapan lima nol"),            # a price: every decimal digit
    ("1.0850", "satu koma nol delapan lima nol"),            # written the English way: still a decimal point
    ("naik 1,02%", "naik satu koma nol dua persen"),
    ("-0,5%", "minus nol koma lima persen"),
    ("+1,2R", "plus satu koma dua R"),
    ("Rp 2,5 T", "dua koma lima triliun rupiah"),
    ("Rp 2,5M", "dua koma lima miliar rupiah"),             # Rp: M = miliar
    ("$5M", "lima juta dolar"),                               # $: M = million
    ("gaji 5jt", "gaji lima juta"),
    ("100K", "seratus ribu"),
    ("250M", "dua ratus lima puluh miliar"),                 # too large for a timeframe: an amount
    ("rasio 1:2", "rasio satu banding dua"),
    ("leverage 1:20", "leverage satu banding dua puluh"),
    ("07:00–10:30 UTC", "pukul tujuh sampai pukul sepuluh tiga puluh UTC"),
    ("pukul 07.00 WIB", "pukul tujuh WIB"),
    ("13.30 WIB", "pukul tiga belas tiga puluh WIB"),
    ("5-10 pip", "lima sampai sepuluh pip"),
    ("2026-11-30", "tiga puluh November dua ribu dua puluh enam"),
    ("Q3", "kuartal ketiga"),
    ("ke-3", "ketiga"),
    ("2x", "dua kali"),
    ("skor 72/100", "skor tujuh puluh dua dari seratus"),
    ("EUR/USD 1,0850", "EUR USD satu koma nol delapan lima nol"),
    ("EURUSD 1,0850", "EURUSD satu koma nol delapan lima nol"),   # not "USD 1,0850" as money
    ("USD/IDR 16.200", "USD IDR enam belas ribu dua ratus"),
    ("S&P 500 & Nasdaq", "S&P lima ratus dan Nasdaq"),
    ("v3.21.7 US10Y", "v3.21.7 US10Y"),                       # inside words: untouched
    ("10 11 12 19 20 21 99 100 101 111 999", "sepuluh sebelas dua belas sembilan belas dua puluh dua puluh satu "
     "sembilan puluh sembilan seratus seratus satu seratus sebelas sembilan ratus sembilan puluh sembilan"),
    ("2.000.000.000 1.000.000", "dua miliar satu juta"),
])
def test_indonesian(text, expected):
    assert say(text, "id") == expected


@pytest.mark.parametrize("text,expected", [
    ("$5,000", "five thousand dollars"),
    ("$25.50", "twenty-five point five dollars"),
    ("up 1.2%", "up one point two percent"),
    ("the 5M chart", "the five minute chart"),
    ("4H and 1D", "four hour and one day"),
    ("$5M deal", "five million dollars deal"),
    ("EUR/USD at 1.0850", "EUR USD at one point zero eight five zero"),
    ("10:30 ET", "ten thirty ET"),
    ("3rd time in Q4", "third time in fourth quarter"),
    ("1,250,000", "one million two hundred fifty thousand"),
    ("a 2-3% move", "a two to three percent move"),
])
def test_english(text, expected):
    assert say(text, "en") == expected


def test_a_news_analysis_has_no_digit_left_to_spell():
    text = ("ANALISA AI · XAUUSD: emas naik 1,25% ke $2.345,60 setelah data NFP 227 ribu (perkiraan 200K). "
            "Sinyal momentum per TF: 1M netral, 5M naik, 15M naik, 1H turun, 4H naik, 1D naik. Support 2.330, "
            "resistance 2.360–2.375; SL 15 pip, TP1 2R, TP2 3,5R; rasio 1:2. Rilis berikutnya 2026-12-05 pukul 20.30 WIB, "
            "Rp 16.250 per dolar, skor 72/100, keyakinan 68%.")
    out = say(text, "id")
    assert not re.search(r"\d", out), out
    assert "satu koma dua lima persen" in out and "lima menit naik" in out and "empat jam naik" in out
    assert "enam belas ribu dua ratus lima puluh rupiah" in out and "pukul dua puluh tiga puluh WIB" in out
    assert "TP satu dua R" in out


def test_number_words_are_exact():
    assert spoken.integer(1_000_000_000_000, "id") == "satu triliun"
    assert spoken.integer(11_011, "id") == "sebelas ribu sebelas"
    assert spoken.integer(1_234_567, "en") == "one million two hundred thirty-four thousand five hundred sixty-seven"
    assert spoken.parse("2,345.60", "id") == (2345, "60") and spoken.parse("2.345,60", "en") == (2345, "60")
    assert spoken.parse("1.2.3", "id") is None


def test_the_voices_use_it():
    t = voice.normalize("Rupiah ke Rp 18.150, IHSG naik 1,02% & BBRI US$5", "id")
    assert t == "Rupiah ke delapan belas ribu seratus lima puluh rupiah, IHSG naik satu koma nol dua persen dan BBRI lima dolar AS"
