---
name: performance
description: Measure the runtime before and after a change. Use when changing a calculation (performance figures, valuations, snapshots, currency conversion), when adding a feature that iterates over transactions, prices, or reporting periods, or when optimizing code.
---

# Measuring performance

Correct results come before speed. Fix a wrong calculation even if the fix makes it slower; the measurement only shows what it costs.

Skip the measurement if the change cannot affect the runtime noticeably, for example a corrected sign or label.

## Measure

- Measure in the running application, not in a unit test or a synthetic setup. Micro-benchmarks may complement this; they do not replace it.
- Measure the user-facing action (opening a view, switching the reporting period, recalculating after a price update): `master` against the branch, same file, same settings.
- If the action is new and has no counterpart on `master`, measure the branch only and say that there is no baseline.
- Use a small file and a large one (many securities, transactions, and years of prices) to see how the cost grows with the data.
- If the result depends on the reporting period, measure a short period (for example one year) and a long one (the full history).
- Run each case several times, discard the first run (JIT warm-up), and report the median.

If you cannot run the application, say so and list the cases to measure. Do not estimate numbers.

## Optimize

- Optimize only code paths that run in production.
- Justify micro-optimizations with a measurement.

## Report

- Put the measured numbers in the pull request, with the platform and machine you measured on.
- Do not claim speedups that were not measured.
