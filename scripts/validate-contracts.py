"""Проверяет OpenAPI и примеры. Нужны openapi-spec-validator и jsonschema."""
import json
from pathlib import Path

from jsonschema import Draft202012Validator
from openapi_spec_validator import validate

root = Path(__file__).resolve().parents[1] / "contracts"
api = json.loads((root / "openapi.json").read_text())
validate(api)
schema = json.loads((root / "events.schema.json").read_text())
Draft202012Validator.check_schema(schema)
validator = Draft202012Validator(schema)
examples = json.loads((root / "examples.json").read_text())
for event in examples:
    validator.validate(event)
assert len(set(event["type"] for event in examples)) == len(schema["oneOf"])
print(len(api["paths"]), "путей,", len(examples), "событий")
