"""Run after filling my_grade in qrels_manual_check.csv. Reports agreement and Cohen's kappa (LLM vs human)."""
import csv, pathlib, collections
ROOT = pathlib.Path(__file__).resolve().parents[1]
rows = [r for r in csv.DictReader(open(ROOT / "qrels_manual_check.csv", encoding="utf-8")) if r["my_grade"].strip() != "" and r["llm_grade"].strip() != ""]
if not rows: raise SystemExit("my_grade is empty: fill it first.")
a = [int(r["llm_grade"]) for r in rows]; b = [int(r["my_grade"]) for r in rows]; n = len(a)
po = sum(x == y for x, y in zip(a, b)) / n
ca, cb = collections.Counter(a), collections.Counter(b)
pe = sum(ca[g] * cb[g] for g in (0, 1, 2)) / n ** 2
kappa = (po - pe) / (1 - pe) if pe < 1 else 1.0
w = lambda x, y: 1 - abs(x - y) / 2  # linear weights
pw = sum(w(x, y) for x, y in zip(a, b)) / n
pew = sum(ca[i] * cb[j] * w(i, j) for i in (0, 1, 2) for j in (0, 1, 2)) / n ** 2
kw = (pw - pew) / (1 - pew) if pew < 1 else 1.0
bin_ = sum((x >= 1) == (y >= 1) for x, y in zip(a, b)) / n
print(f"n={n} agreement={po:.3f} kappa={kappa:.3f} weighted_kappa={kw:.3f} binary_agreement(rel>=1)={bin_:.3f}")
