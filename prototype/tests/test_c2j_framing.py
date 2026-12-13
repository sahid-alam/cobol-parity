from parity.javarun import _unframe


def test_unframe_strips_only_exact_newline_framing(tmp_path):
    framed = b"abc\ndef\n"
    assert _unframe(framed, 3, tmp_path, "f") == b"abcdef"
    assert "2 newline record terminators" in (tmp_path / "framing.txt").read_text()
    # anything else is compared exactly as written
    assert _unframe(b"abcdef", 3, tmp_path, "g") == b"abcdef"
    assert _unframe(b"abc\nde\n", 3, tmp_path, "h") == b"abc\nde\n"
    assert _unframe(b"abcXdefX", 3, tmp_path, "i") == b"abcXdefX"
    assert _unframe(b"", 3, tmp_path, "j") == b""
