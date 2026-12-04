"""Local CSV and XLSX operations; import openpyxl only when needed."""
from __future__ import annotations

import csv
from pathlib import Path
from typing import Any, Iterable, Mapping


def write_csv(path: str | Path, rows: Iterable[Mapping[str, Any]]) -> Path:
    rows = list(rows)
    out = Path(path)
    with out.open("w", newline="", encoding="utf-8") as f:
        if rows:
            writer = csv.DictWriter(f, fieldnames=list(rows[0]))
            writer.writeheader()
            writer.writerows(rows)
    return out


def write_workbook(path: str | Path, sheets: Iterable[tuple[str, Iterable[Iterable[Any]]]]) -> Path:
    """Write ordered named row collections (including duplicate sheet titles)."""
    from openpyxl import Workbook

    wb = Workbook()
    wb.remove(wb.active)
    for name, rows in sheets:
        ws = wb.create_sheet(name[:31] or "Sheet")
        for row in rows:
            ws.append(list(row))
    wb.save(path)
    return Path(path)


def _mapping_rows(rows: Iterable[Mapping[str, Any]]):
    rows = iter(rows)
    first = next(rows, None)
    if first is not None:
        fields = list(first)
        yield fields
        yield [first.get(f) for f in fields]
        for row in rows:
            yield [row.get(f) for f in fields]


def write_xlsx(path: str | Path, sheets: Mapping[str, Iterable[Mapping[str, Any]]]) -> Path:
    return write_workbook(path, ((name, _mapping_rows(rows)) for name, rows in sheets.items()))


def csv_to_xlsx(input_path: str | Path, output_path: str | Path, *, sheet_name: str = "Sheet1") -> Path:
    out = Path(output_path)
    out.parent.mkdir(parents=True, exist_ok=True)
    with Path(input_path).open(newline="", encoding="utf-8-sig") as f:
        return write_workbook(out, [(sheet_name or "Sheet1", csv.reader(f))])


def _write_sheet_csv(ws, out: Path) -> Path:
    with out.open("w", newline="", encoding="utf-8") as f:
        writer = csv.writer(f)
        for row in ws.iter_rows(values_only=True):
            writer.writerow(["" if v is None else v for v in row])
    return out


def xlsx_to_csv(input_path: str | Path, output_path: str | Path, *, sheet: str | int | None = None) -> Path:
    from openpyxl import load_workbook

    out = Path(output_path)
    out.parent.mkdir(parents=True, exist_ok=True)
    wb = load_workbook(str(input_path), data_only=False, read_only=True)
    try:
        ws = wb[sheet] if isinstance(sheet, str) else wb.worksheets[0 if sheet is None else sheet]
        return _write_sheet_csv(ws, out)
    finally:
        wb.close()


def xlsx_to_csvs(input_path: str | Path, output_dir: str | Path) -> list[Path]:
    from openpyxl import load_workbook

    out = Path(output_dir)
    out.mkdir(parents=True, exist_ok=True)
    wb = load_workbook(str(input_path), data_only=False, read_only=True)
    try:
        outputs = []
        for ws in wb.worksheets:
            safe = "".join(ch if ch.isalnum() or ch in "._-" else "_" for ch in ws.title).strip("_") or "sheet"
            outputs.append(_write_sheet_csv(ws, out / f"{safe}.csv"))
        return outputs
    finally:
        wb.close()
