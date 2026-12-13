import json
from decimal import ROUND_DOWN, Decimal

import pytest

from parity import gen, paths, zoned
from parity.model import ParityError

P = "CBACT04C"
REQUIRED_TAGS = {
    "trunc-boundary",
    "negative-balance",
    "zero-rate",
    "default-fallback",
    "multi-category",
    "overflow-monthly-int",
    "overflow-balance",
    "last-account",
    "single-record",
    "empty-input",
}
COUNT = 6


@pytest.fixture(scope="module")
def out(tmp_path_factory):
    with pytest.MonkeyPatch.context() as mp:
        mp.setattr(paths, "OUT", tmp_path_factory.mktemp("out"))
        gen.generate(P, count=COUNT, seed=1)
        yield paths.program_dir(P) / "datasets"


def lines(ds_dir, name):
    data = (ds_dir / f"{name}.txt").read_bytes()
    assert not data or data.endswith(b"\n")
    return [line.decode("ascii") for line in data.split(b"\n")[:-1]]


def meta(ds_dir):
    return json.loads((ds_dir / "meta.json").read_text())


def all_datasets(out):
    return sorted(p for p in out.iterdir() if p.is_dir())


def snapshot(root):
    return {p.relative_to(root): p.read_bytes() for p in sorted(root.rglob("*")) if p.is_file()}


def test_dataset_names(out):
    names = [p.name for p in all_datasets(out)]
    seeds = [f"seed-{i:03d}" for i in range(1, COUNT + 1)]
    assert names == sorted(["abend-missing-default", "edge", "edge-empty", "edge-single", *seeds])


def test_deterministic_and_replaces_cleanly(out, tmp_path, monkeypatch):
    monkeypatch.setattr(paths, "OUT", tmp_path)
    stale = paths.dataset_dir(P, "stale")
    stale.mkdir(parents=True)
    stale_run = paths.run_dir(P, "seed-001", "cobol")
    stale_run.mkdir(parents=True)
    gen.generate(P, count=COUNT, seed=1)
    assert not stale.exists()
    assert not stale_run.exists()  # runs of the previous datasets are removed too
    assert snapshot(paths.program_dir(P) / "datasets") == snapshot(out)
    gen.generate(P, count=2, seed=1)  # fewer seeds: the old seed-003.. dirs must go
    assert paths.datasets(P)[-1] == "seed-002"


def test_seed_changes_random_data_only(out, tmp_path, monkeypatch):
    monkeypatch.setattr(paths, "OUT", tmp_path)
    gen.generate(P, count=1, seed=99)
    other = paths.program_dir(P) / "datasets"
    assert snapshot(other / "edge") == snapshot(out / "edge")
    assert lines(other / "seed-001", "tcatbal") != lines(out / "seed-001", "tcatbal")
    assert meta(other / "seed-001")["seed"] == 100


def test_record_lengths_sorted_unique(out):
    for ds in all_datasets(out):
        counts = meta(ds)["records"]
        for f in paths.load_spec(P)["files"]:
            if f["role"] == "output":
                continue
            recs = lines(ds, f["name"])
            assert counts[f["name"]] == len(recs)
            assert all(len(r) == f["length"] for r in recs), (ds.name, f["name"])
            off, n = f["key"]
            keys = [r[off : off + n] for r in recs]
            assert keys == sorted(keys), (ds.name, f["name"])
            assert len(set(keys)) == len(keys), (ds.name, f["name"])


def test_numeric_fields_use_ascii_sign_convention(out):
    """Every numeric field decodes as fact 1 zoned decimal (no EBCDIC overpunch, fact 2)."""
    signed = {"tcatbal": [(17, 28)], "discgrp": [(16, 22)]}
    signed["acctdata"] = [(12, 24), (24, 36), (36, 48), (78, 90), (90, 102)]
    unsigned = {"tcatbal": [(0, 11), (13, 17)], "discgrp": [(12, 16)], "acctdata": [(0, 11)]}
    unsigned["cardxref"] = [(16, 25), (25, 36)]
    negatives = 0
    for ds in all_datasets(out):
        for name, spans in signed.items():
            for r in lines(ds, name):
                for a, b in spans:
                    negatives += zoned.decode(r[a:b], 2, True) < 0
        for name, spans in unsigned.items():
            for r in lines(ds, name):
                for a, b in spans:
                    zoned.decode(r[a:b], 0, False)
    assert negatives > 0


def check_integrity(ds):
    accts = {r[:11] for r in lines(ds, "acctdata")}
    xref_accts = [r[25:36] for r in lines(ds, "cardxref")]
    for acct in {r[:11] for r in lines(ds, "tcatbal")}:
        assert acct in accts, (ds.name, acct)
        assert xref_accts.count(acct) == 1, (ds.name, acct)


def missing_defaults(ds):
    defaults = {r[10:16] for r in lines(ds, "discgrp") if r[:10] == "DEFAULT   "}
    return {r[11:17] for r in lines(ds, "tcatbal")} - defaults


def test_referential_integrity_and_default_coverage(out):
    for ds in all_datasets(out):
        check_integrity(ds)
        abend = any(t.startswith("abend-") for t in meta(ds)["tags"])
        assert bool(missing_defaults(ds)) == abend, ds.name


def test_edge_tags(out):
    tags = {t for name in ("edge", "edge-single", "edge-empty") for t in meta(out / name)["tags"]}
    assert tags >= REQUIRED_TAGS
    edge = meta(out / "edge")
    assert set(edge["tags"]) >= REQUIRED_TAGS - {"single-record", "empty-input"}
    assert {c["tag"] for c in edge["cases"]} == set(edge["tags"])
    case_accts = {a for c in edge["cases"] for a in c["accounts"]}
    assert case_accts <= set(edge["expected"]["accounts"])
    assert meta(out / "edge-single")["records"]["tcatbal"] == 1
    assert meta(out / "edge-empty")["records"]["tcatbal"] == 0
    assert meta(out / "edge-empty")["records"]["acctdata"] > 0


def test_edge_expected_covers_every_account(out):
    for name in ("edge", "edge-single", "edge-empty", "abend-missing-default"):
        ds = out / name
        expected = meta(ds)["expected"]
        assert sorted(expected["accounts"]) == [r[:11] for r in lines(ds, "acctdata")]
        cards = {r[25:36]: r[:16] for r in lines(ds, "cardxref")}
        for tx in expected["transactions"]:
            assert cards[tx["acct"]] == tx["card"]
    assert meta(out / "abend-missing-default")["expected"]["rc"] == 16


def test_edge_card_order_differs_from_account_order(out):
    xref = lines(out / "edge", "cardxref")
    assert [r[25:36] for r in xref] != sorted(r[25:36] for r in xref)


def rates(ds):
    return {
        (r[:10].strip(), r[10:16]): zoned.decode(r[16:22], 2, True) for r in lines(ds, "discgrp")
    }


def test_random_datasets_cover_the_interesting_space(out):
    seeds = [ds for ds in all_datasets(out) if ds.name.startswith("seed-")]
    seen = dict.fromkeys(
        [
            "neg_bal",
            "zero_rate",
            "high_rate",
            "neg_rate",
            "fallback",
            "boundary",
            "huge_bal",
            "double_trap",
            "no_activity",
        ],
        0,
    )
    for ds in seeds:
        rate = rates(ds)
        groups = {r[:11]: r[112:122].strip() for r in lines(ds, "acctdata")}
        tcat = lines(ds, "tcatbal")
        assert 10 <= len(groups) <= 60
        per_acct = {}
        cent = Decimal("0.01")
        for r in tcat:
            per_acct[r[:11]] = per_acct.get(r[:11], 0) + 1
            bal = zoned.decode(r[17:28], 2, True)
            key = (groups[r[:11]], r[11:17])
            if key not in rate:
                seen["fallback"] += 1
                key = ("DEFAULT", r[11:17])
            interest = bal * rate[key] / 1200
            seen["neg_bal"] += bal < 0
            seen["huge_bal"] += abs(bal) >= 10**8
            seen["zero_rate"] += rate[key] == 0
            seen["high_rate"] += rate[key] >= 1000
            seen["neg_rate"] += rate[key] < 0
            # exact whole cents that binary floating point truncates one cent low
            double = Decimal(float(bal) * float(rate[key]) / 1200).quantize(cent, ROUND_DOWN)
            seen["double_trap"] += interest == interest.quantize(cent) and double != interest
            # third decimal >= 5: truncating and rounding give different cents
            seen["boundary"] += abs(interest) * 100 % 1 >= Decimal("0.5")
        assert all(1 <= n <= 5 for n in per_acct.values())
        seen["no_activity"] += len(groups) - len(per_acct)
        for r in lines(ds, "acctdata"):
            assert zoned.decode(r[78:90], 2, True) != 0
            assert zoned.decode(r[90:102], 2, True) != 0
    assert all(seen.values()), seen


def test_edge_values_hand_check():
    """Spot-check the hand-computed literals in gen.py with plain Decimal arithmetic."""

    def trunc(v, digits):
        q = v.quantize(Decimal("0.01"), rounding=ROUND_DOWN)
        return q % Decimal(10**digits)

    assert trunc(Decimal("1234.56") * Decimal("18.99") / 1200, 9) == Decimal("19.53")
    assert trunc(Decimal("-1234.29") * 24 / 1200, 9) == Decimal("-24.68")
    assert trunc(Decimal(gen.MAX_BAL) * Decimal("9999.99") / 1200, 9) == Decimal(gen.OVF)
    assert trunc(Decimal("9999999990.00") + Decimal("18.99"), 10) == Decimal("8.99")


def test_generator_refuses_values_that_do_not_fit():
    with pytest.raises(ParityError):
        gen._z("1000.00", 3, 2, True)
    with pytest.raises(ParityError):
        gen._z("1.234", 3, 2, True)
    with pytest.raises(ParityError):
        gen._z("-1", 3, 0, False)
    assert gen._z("-12.34", 4, 2, True) == "00123t"


def test_unknown_program():
    with pytest.raises(ParityError):
        gen.generate("NOPE")
