"""Zoned decimal (USAGE DISPLAY) as GnuCOBOL writes it on ASCII (CONTRACTS.md facts 1-4)."""

from __future__ import annotations

from decimal import ROUND_DOWN, Decimal

from parity.model import ParityError

_NEG = {chr(ord("p") + d): str(d) for d in range(10)}  # p..y = negative 0..9


def encode(value: Decimal | int | str, int_digits: int, scale: int, signed: bool) -> str:
    """Store `value` the way a COBOL MOVE/COMPUTE without ROUNDED / SIZE ERROR would."""
    v = Decimal(value)
    digits = int(abs(v).scaleb(scale).to_integral_value(rounding=ROUND_DOWN))
    digits %= 10 ** (int_digits + scale)  # high-order truncation
    text = str(digits).zfill(int_digits + scale)
    if signed and v < 0 and digits:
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
    if not body.isdigit():
        raise ParityError(f"invalid zoned decimal: {text!r}")
    value = Decimal(int(body)).scaleb(-scale)
    return -value if negative else value
