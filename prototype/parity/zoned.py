"""Zoned decimal (USAGE DISPLAY) as GnuCOBOL writes it on ASCII (CONTRACTS.md facts 1-4)."""

from __future__ import annotations

from decimal import ROUND_DOWN, Decimal

from parity.model import ParityError

_NEG = {chr(ord("p") + d): str(d) for d in range(10)}  # p..y = negative 0..9


def encode(
    value: Decimal | int | str, int_digits: int, scale: int, signed: bool, *, move: bool = False
) -> str:
    """Store `value` the way GnuCOBOL does without ROUNDED / ON SIZE ERROR.

    The sign is decided before high-order truncation, so an overflow that leaves only zeros
    keeps a negative sign ("000p"). COMPUTE decides it after low-order truncation (-0.04 into
    V9 is "0000"); MOVE copies the source sign as is (-0.001 into V99 is "00000p").
    """
    v = Decimal(value)
    scaled = int(abs(v).scaleb(scale).to_integral_value(rounding=ROUND_DOWN))
    negative = v < 0 and (move or scaled != 0)
    text = str(scaled % 10 ** (int_digits + scale)).zfill(int_digits + scale)
    if signed and negative:
        text = text[:-1] + chr(ord(text[-1]) + 0x40)
    return text


def decode(text: str, scale: int, signed: bool) -> Decimal:
    if not text:
        raise ParityError("empty zoned field")
    last, negative = text[-1], False
    if last in _NEG:
        if not signed:
            raise ParityError(f"negative sign in unsigned field: {text!r}")
        last, negative = _NEG[last], True
    body = text[:-1] + last
    if not (body.isascii() and body.isdigit()):
        raise ParityError(f"invalid zoned decimal: {text!r}")
    value = Decimal(int(body)).scaleb(-scale)
    return value.copy_negate() if negative else value  # keeps negative zero (-0.00)
