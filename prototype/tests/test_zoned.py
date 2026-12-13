from decimal import Decimal

import pytest

from parity import zoned
from parity.model import ParityError

# Expected strings are bytes GnuCOBOL 3.2 -std=ibm wrote (tests/fixtures/probe, CONTRACTS §2).
CASES = [
    ("12.34", 4, 2, True, "001234"),
    ("-12.34", 4, 2, True, "00123t"),
    ("19.536", 9, 2, True, "00000001953"),  # truncation, no ROUNDED
    ("-24.6912", 9, 2, True, "0000000246y"),
    ("8333324999.916", 9, 2, True, "33332499991"),  # high-order truncation
    ("10015824998.99", 10, 2, True, "001582499899"),
    ("-33.30", 10, 2, True, "00000000333p"),
    ("0", 4, 2, True, "000000"),
    ("-5", 3, 0, False, "005"),  # unsigned keeps magnitude
    ("-1000", 3, 1, True, "000p"),  # overflow to zero keeps the sign
    ("-1000.04", 3, 1, True, "000p"),
    ("-0.04", 3, 1, True, "0000"),  # COMPUTE: zero after low-order truncation is positive
]


def test_move_keeps_source_sign():
    assert zoned.encode(Decimal("-0.001"), 4, 2, True, move=True) == "00000p"


@pytest.mark.parametrize(("value", "i", "s", "signed", "text"), CASES)
def test_encode(value, i, s, signed, text):
    assert zoned.encode(Decimal(value), i, s, signed) == text


@pytest.mark.parametrize("text", ["001234", "00123t", "0000000246y", "00000000333p"])
def test_roundtrip(text):
    assert zoned.encode(zoned.decode(text, 2, True), len(text) - 2, 2, True) == text


def test_decode_rejects_ebcdic_overpunch():
    with pytest.raises(ParityError):
        zoned.decode("00123{", 2, True)


@pytest.mark.parametrize("text", ["00123{", "0001²s", ""])
def test_decode_rejects_non_ascii_and_empty(text):
    with pytest.raises(ParityError):
        zoned.decode(text, 2, True)


def test_decode_keeps_negative_zero():
    v = zoned.decode("00000000000p", 2, True)
    assert v == 0 and v.is_signed()
