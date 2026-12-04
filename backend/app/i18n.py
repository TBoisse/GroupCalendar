import json
from pathlib import Path

LANGUAGES = {"fr": "Français", "en": "English", "es": "Español"}
DEFAULT_LANGUAGE = "fr"
STRINGS = {code: json.loads((Path(__file__).parent / "i18n" / f"{code}.json").read_text("utf-8")) for code in LANGUAGES}


def translate(lang: str | None, key: str, **values) -> str:
    return STRINGS.get(lang or "", STRINGS[DEFAULT_LANGUAGE])[key].format(**values)
