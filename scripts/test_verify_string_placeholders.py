from pathlib import Path
import verify_string_placeholders as vsp


def _write_strings(path: Path, body: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n{body}\n</resources>\n', encoding="utf-8")


def test_extract_placeholders_ignores_escaped_percent_and_orders_positions():
    assert vsp.extract_placeholders("Battery is %1$d%% before %2$s") == [("1", "d"), ("2", "s")]
    assert vsp.extract_placeholders("%2$s の前に %1$d%%") == [("1", "d"), ("2", "s")]
    assert vsp.extract_placeholders("Plain 100%% text") == []


def test_check_module_passes_on_matching_reordered_placeholders(tmp_path: Path):
    res = tmp_path / "app" / "src" / "main" / "res"
    _write_strings(
        res / "values" / "strings.xml",
        '<string name="greeting">Alarm %1$s in %2$d min</string>\n'
        '<plurals name="items"><item quantity="one">%1$d item</item><item quantity="other">%1$d items</item></plurals>',
    )
    _write_strings(
        res / "values-ja" / "strings.xml",
        '<string name="greeting">%2$d分後にアラーム %1$s</string>\n'
        '<plurals name="items"><item quantity="other">%1$d件</item></plurals>',
    )
    assert vsp.check_module(res) == []


def test_check_module_flags_placeholder_mismatch_and_broken_xml(tmp_path: Path):
    res = tmp_path / "app" / "src" / "main" / "res"
    _write_strings(
        res / "values" / "strings.xml",
        '<string name="battery">Battery %1$d%%</string>',
    )
    _write_strings(
        res / "values-de" / "strings.xml",
        '<string name="battery">Akku %1$s%%</string>',
    )
    broken = res / "values-fr" / "strings.xml"
    broken.parent.mkdir(parents=True, exist_ok=True)
    broken.write_text("<resources><string name='x'>unclosed", encoding="utf-8")

    errors = vsp.check_module(res)
    assert any("values-de" in err and "placeholder mismatch" in err for err in errors)
    assert any("values-fr" in err and "XML parse error" in err for err in errors)
