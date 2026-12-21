from __future__ import annotations

import argparse
import fcntl
import hashlib
import json
import re
import subprocess
import sys

from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path

import pyarrow.parquet as pq

from intelligence_recipe import DEFAULT_RECIPE

from validate_intelligence_release import (
    ASSESSMENTS,
    MODEL_VERSION,
    ROOT,
    IntelligenceReleaseValidator,
    canonical_json,
    checksum,
    methodology_version,
    publish_release,
    require,
    safe_path,
)


PIPELINE_VERSION = "1.0.1"

RECIPE = DEFAULT_RECIPE.name

RECENT_START_YEAR = DEFAULT_RECIPE.recent_start_year
BASELINE_END_YEAR = DEFAULT_RECIPE.baseline_end_year
PRICE_REFERENCE_YEAR = DEFAULT_RECIPE.price_reference_year

THROUGH_YEAR = DEFAULT_RECIPE.market_through_year
THROUGH_MONTH = DEFAULT_RECIPE.market_through_month


@dataclass(frozen=True)
class Stage:

    name: str
    phase: str
    script: str
    arguments: tuple[str, ...]
    directory: Path
    expected_files: tuple[str, ...]

    assessment: str | None = None
    assessment_version: str | None = None

    @property
    def command(self):

        return [
            sys.executable,
            str(ROOT / "scripts" / self.script),
            *self.arguments,
        ]

    @property
    def output(self):

        return ROOT / self.directory


def read_json(path):

    with path.open(
        "r",
        encoding="utf-8",
    ) as stream:

        document = json.load(stream)

    require(
        isinstance(document, dict),
        f"Expected JSON object: {path}",
    )

    return document


def build_stages(catalog_id):

    arguments = (
        "--catalog-id",
        catalog_id,
    )

    baseline_arguments = (
        "--recent-start-year",
        str(RECENT_START_YEAR),
        "--baseline-end-year",
        str(BASELINE_END_YEAR),
    )

    facts = (
        Path("processed/facts")
        / catalog_id
    )

    stages = [
        Stage(
            name="reference_dimensions",
            phase="normalization",
            script="reference_dimensions.py",
            arguments=arguments,
            directory=(
                Path("processed/reference")
                / catalog_id
            ),
            expected_files=(
                "dim_geography.parquet",
                "dim_commodity.parquet",
            ),
        ),
        Stage(
            name="indicator_dimension",
            phase="normalization",
            script="indicator_dimension.py",
            arguments=arguments,
            directory=(
                Path("processed/indicator")
                / catalog_id
            ),
            expected_files=(
                "dim_indicator.parquet",
            ),
        ),
        Stage(
            name="normalize_usda",
            phase="normalization",
            script="normalize_usda.py",
            arguments=arguments,
            directory=facts / "usda",
            expected_files=(
                "fact_agricultural_volume.parquet",
                "fact_agricultural_rate.parquet",
            ),
        ),
        Stage(
            name="normalize_faf",
            phase="normalization",
            script="normalize_faf.py",
            arguments=arguments,
            directory=facts / "faf",
            expected_files=(
                "fact_freight_flow_faf5.parquet",
                "fact_freight_flow_faf6.parquet",
            ),
        ),
        Stage(
            name="normalize_market_indicators",
            phase="normalization",
            script="normalize_market_indicators.py",
            arguments=arguments,
            directory=facts / "market_indicators",
            expected_files=(
                "fact_border_crossing.parquet",
                "fact_fuel_price.parquet",
                "fact_transportation_indicator.parquet",
                "fact_trucking_price_index.parquet",
            ),
        ),
        Stage(
            name="validate_analytical_data",
            phase="source_validation",
            script="validate_analytical_data.py",
            arguments=arguments,
            directory=(
                Path("results/validation")
                / catalog_id
            ),
            expected_files=(
                "analytical_validation.json",
            ),
        ),
    ]

    baseline_assessments = {
        "agricultural_volume",
        "cross_border",
        "agricultural_evidence",
        "cross_border_agriculture",
    }

    foundational = {
        "agricultural_volume",
        "agricultural_rates",
        "structural_freight",
        "international_gateways",
        "cross_border",
        "market_indicators",
    }

    order = [
        "agricultural_volume",
        "agricultural_rates",
        "structural_freight",
        "international_gateways",
        "cross_border",
        "market_indicators",
        "agricultural_evidence",
        "cross_border_agriculture",
        "directional_freight",
        "market_pressure",
        "seasonal_reliability",
    ]

    for name in order:

        version, names = ASSESSMENTS[name]

        stage_arguments = arguments

        if name in baseline_assessments:

            stage_arguments += baseline_arguments

        if name == "market_indicators":

            stage_arguments += (
                "--reference-year",
                str(PRICE_REFERENCE_YEAR),
            )

        expected = tuple(
            f"{product}.parquet"
            for product in names.split()
        )

        stages.append(
            Stage(
                name=name,
                phase=(
                    "foundational_assessment"
                    if name in foundational
                    else "dependent_assessment"
                ),
                script=f"assess_{name}.py",
                arguments=stage_arguments,
                directory=(
                    Path("results/assessments")
                    / catalog_id
                    / name
                    / version
                ),
                expected_files=(
                    "manifest.json",
                    *expected,
                ),
                assessment=name,
                assessment_version=version,
            )
        )

    require(
        len(stages) == 17,
        "Unexpected pipeline stage count.",
    )

    return stages


def inspect_stage(stage):

    output = stage.output

    if not output.exists():

        return "BUILD", []

    if not output.is_dir():

        return (
            "BLOCKED",
            ["Expected output directory."],
        )

    missing = [
        name
        for name in stage.expected_files
        if not (output / name).is_file()
    ]

    if missing:

        return (
            "BLOCKED",
            [
                f"Missing expected file: {name}"
                for name in missing
            ],
        )

    expected_parquet = {
        name
        for name in stage.expected_files
        if name.endswith(".parquet")
    }

    actual_parquet = {
        path.name
        for path in output.glob("*.parquet")
    }

    if expected_parquet != actual_parquet:

        return (
            "BLOCKED",
            [
                "Unexpected physical Parquet inventory.",
                f"Expected: {sorted(expected_parquet)}",
                f"Observed: {sorted(actual_parquet)}",
            ],
        )

    return "REUSE CANDIDATE", []


def verify_assessment(stage, catalog_id):

    manifest = read_json(
        stage.output / "manifest.json"
    )

    require(
        manifest["catalog_id"] == catalog_id,
        f"Catalog mismatch: {stage.name}",
    )

    require(
        manifest["methodology_version"]
        == methodology_version(
            stage.assessment_version
        ),
        f"Methodology mismatch: {stage.name}",
    )

    require(
        manifest.get(
            "assessment",
            stage.name,
        ) == stage.name,
        f"Assessment identity mismatch: {stage.name}",
    )

    expected = {
        name
        for name in stage.expected_files
        if name.endswith(".parquet")
    }

    products = manifest["products"]

    declared = {
        product["file"]
        for product in products
    }

    require(
        len(products) == len(declared),
        f"Duplicate declared product: {stage.name}",
    )

    require(
        declared == expected,
        f"Product membership mismatch: {stage.name}",
    )

    for product in products:

        require(
            product["file"]
            == f"{product['name']}.parquet",
            f"Invalid product filename: {stage.name}",
        )

        path = (
            stage.output / product["file"]
        )

        metadata = pq.read_metadata(path)

        require(
            metadata.num_rows
            == product["records"],
            f"Record count mismatch: {path}",
        )

        require(
            path.stat().st_size
            == product["bytes"],
            f"File size mismatch: {path}",
        )

        if "sha256" in product:

            require(
                checksum(path)
                == product["sha256"],
                f"Checksum mismatch: {path}",
            )

    dependencies = manifest.get(
        "dependencies",
        manifest.get("inputs", []),
    )

    if isinstance(dependencies, dict):

        dependencies = list(
            dependencies.values()
        )

    require(
        isinstance(dependencies, list),
        f"Invalid dependency contract: {stage.name}",
    )

    for dependency in dependencies:

        path = safe_path(
            dependency["path"]
        )

        require(
            checksum(path)
            == dependency["sha256"],
            f"Dependency checksum mismatch: {path}",
        )

        if "records" in dependency:

            require(
                pq.read_metadata(path).num_rows
                == dependency["records"],
                f"Dependency record mismatch: {path}",
            )

        if "manifest" in dependency:

            upstream = safe_path(
                dependency["manifest"]
            )

            require(
                checksum(upstream)
                == dependency["manifest_sha256"],
                f"Upstream manifest mismatch: {upstream}",
            )


def verify_stage(stage, catalog_id):

    status, details = inspect_stage(stage)

    require(
        status == "REUSE CANDIDATE",
        f"Stage output incomplete: "
        f"{stage.name}: {details}",
    )

    for filename in stage.expected_files:

        path = stage.output / filename

        require(
            path.stat().st_size > 0,
            f"Empty output file: {path}",
        )

        if path.suffix == ".parquet":

            metadata = pq.read_metadata(path)

            require(
                metadata.num_rows >= 0,
                f"Invalid Parquet metadata: {path}",
            )

    if stage.assessment is not None:

        verify_assessment(
            stage,
            catalog_id,
        )

    if stage.phase == "source_validation":

        document = read_json(
            stage.output
            / "analytical_validation.json"
        )

        require(
            document["status"] == "PASS",
            "Normalized analytical model "
            "has not passed validation.",
        )

        require(
            document["catalog_id"] == catalog_id,
            "Normalization catalog mismatch.",
        )

        require(
            document["model_version"]
            == MODEL_VERSION,
            "Normalization model mismatch.",
        )


def verify_catalog_identity(catalog_id):

    require(
        re.fullmatch(
            r"[0-9a-f]{64}",
            catalog_id,
        ) is not None,
        "Invalid catalog identifier.",
    )

    directory = (
        ROOT
        / "processed/catalog"
        / catalog_id
    )

    path = directory / "source_catalog.json"

    require(
        path.is_file(),
        f"Source catalog unavailable: {path}",
    )

    require(
        (
            directory
            / "dim_source_release.parquet"
        ).is_file(),
        "Missing source release dimension.",
    )

    document = read_json(path)

    require(
        document["catalog_id"] == catalog_id,
        "Source catalog identity mismatch.",
    )

    require(
        document["model_version"]
        == MODEL_VERSION,
        "Unsupported analytical model.",
    )


def verify_expected_release(
    catalog_id,
    release_id,
):

    require(
        re.fullmatch(
            r"[0-9a-f]{64}",
            release_id,
        ) is not None,
        "Invalid expected release identifier.",
    )

    path = (
        ROOT
        / "results/releases"
        / catalog_id
        / f"{release_id}.json"
    )

    require(
        path.is_file(),
        f"Expected release unavailable: {path}",
    )

    document = read_json(path)

    declared = document.pop(
        "release_id"
    )

    calculated = hashlib.sha256(
        canonical_json(document)
    ).hexdigest()

    require(
        declared == release_id
        and calculated == release_id,
        "Expected release identity mismatch.",
    )

    require(
        document["catalog_id"] == catalog_id,
        "Expected release catalog mismatch.",
    )

    require(
        document["status"] == "PASS",
        "Expected release is not validated.",
    )

    selected = {
        item["assessment"]: item["version"]
        for item in document["assessments"]
    }

    expected = {
        assessment: version
        for assessment, (
            version,
            _,
        ) in ASSESSMENTS.items()
    }

    require(
        selected == expected,
        "Expected release recipe mismatch.",
    )

    print("PASS | Existing release identity")


def show_plan(stages):

    print("\n===== PIPELINE EXECUTION PLAN =====")

    counts = {
        "BUILD": 0,
        "REUSE CANDIDATE": 0,
        "BLOCKED": 0,
    }

    for number, stage in enumerate(
        stages,
        start=1,
    ):

        status, details = inspect_stage(
            stage
        )

        counts[status] += 1

        print(
            f"{number:02d} | "
            f"{status:17s} | "
            f"{stage.name}"
        )

        for detail in details:

            print(f"     {detail}")

    print(
        f"18 | {'VALIDATE':17s} | "
        "integrated_intelligence_release"
    )

    print("\n===== EXECUTION PLAN SUMMARY =====")

    for status, count in counts.items():

        print(
            f"{status:20s} {count:>3}"
        )

    return counts


def execute_stage(stage, log_directory):

    status, details = inspect_stage(
        stage
    )

    require(
        status == "BUILD",
        f"Refusing to overwrite stage: "
        f"{stage.name}: {details}",
    )

    log_path = (
        log_directory
        / f"{stage.name}.log"
    )

    print(
        f"\n===== EXECUTE: "
        f"{stage.name.upper()} =====",
        flush=True,
    )

    print(
        "Command: "
        + " ".join(stage.command),
        flush=True,
    )

    with log_path.open(
        "x",
        encoding="utf-8",
    ) as log:

        log.write(
            "Command: "
            + " ".join(stage.command)
            + "\n\n"
        )

        log.flush()

        with subprocess.Popen(
            stage.command,
            cwd=ROOT,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            encoding="utf-8",
            errors="replace",
            bufsize=1,
        ) as process:

            require(
                process.stdout is not None,
                "Unable to capture stage output.",
            )

            try:

                for line in process.stdout:

                    print(
                        line,
                        end="",
                        flush=True,
                    )

                    log.write(line)
                    log.flush()

                return_code = process.wait()

            except BaseException:

                process.terminate()

                try:

                    process.wait(timeout=10)

                except subprocess.TimeoutExpired:

                    process.kill()
                    process.wait()

                raise

    require(
        return_code == 0,
        f"Stage failed: {stage.name}; "
        f"exit code={return_code}; "
        f"log={log_path}",
    )


def write_run_report(
    directory,
    report,
):

    path = directory / "run_report.json"

    with path.open(
        "x",
        encoding="utf-8",
    ) as stream:

        json.dump(
            report,
            stream,
            indent=2,
            sort_keys=True,
        )

        stream.write("\n")

    print(f"Pipeline run report: {path}")


def utc_now():

    return datetime.now(
        timezone.utc
    ).isoformat()


def run_pipeline(
    catalog_id,
    stages,
    expected_release_id,
    publish,
):

    lock_directory = (
        ROOT
        / "results/pipeline"
        / catalog_id
    )

    lock_directory.mkdir(
        parents=True,
        exist_ok=True,
    )

    lock_path = (
        lock_directory
        / ".pipeline.lock"
    )

    with lock_path.open("a+") as lock:

        try:

            fcntl.flock(
                lock.fileno(),
                fcntl.LOCK_EX
                | fcntl.LOCK_NB,
            )

        except BlockingIOError as error:

            raise RuntimeError(
                "Another pipeline is already "
                f"running for catalog {catalog_id}."
            ) from error

        run_locked_pipeline(
            catalog_id,
            stages,
            expected_release_id,
            publish,
            lock_directory,
        )


def run_locked_pipeline(
    catalog_id,
    stages,
    expected_release_id,
    publish,
    lock_directory,
):

    timestamp = datetime.now(
        timezone.utc
    ).strftime(
        "%Y%m%dT%H%M%S%fZ"
    )

    run_directory = (
        lock_directory
        / timestamp
    )

    run_directory.mkdir(
        exist_ok=False
    )

    report = {
        "pipeline_version": PIPELINE_VERSION,
        "recipe": RECIPE,
        "recipe_fingerprint": DEFAULT_RECIPE.fingerprint(),
        "recipe_configuration": DEFAULT_RECIPE.snapshot(),
        "catalog_id": catalog_id,
        "started_at": utc_now(),
        "status": "RUNNING",
        "publication_requested": publish,
        "expected_release_id": (
            expected_release_id
        ),
        "stages": [],
    }

    active_stage = None

    normalized_verified = False

    try:

        plan = show_plan(stages)

        require(
            plan["BLOCKED"] == 0,
            "Pipeline contains incomplete outputs. "
            "No assessment will be overwritten.",
        )

        if expected_release_id is not None:

            verify_expected_release(
                catalog_id,
                expected_release_id,
            )

            require(
                plan["BUILD"] == 0,
                "Cannot reproduce an existing "
                "release with missing stages.",
            )

        if plan["BUILD"] > 0:

            print(
                "\n===== PREVALIDATE SOURCE INPUTS ====="
            )

            preliminary = (
                IntelligenceReleaseValidator(
                    catalog_id
                )
            )

            preliminary.validate_catalog()

        total_built = 0
        total_reused = 0

        for stage in stages:

            active_stage = stage.name

            started = utc_now()

            status, details = inspect_stage(
                stage
            )

            require(
                status != "BLOCKED",
                f"Blocked stage: "
                f"{stage.name}: {details}",
            )

            if (
                stage.assessment is not None
                and not normalized_verified
                and plan["BUILD"] > 0
            ):

                preliminary.validate_normalization()

                preliminary.validate_dimensions()

                normalized_verified = True

            if status == "BUILD":

                execute_stage(
                    stage,
                    run_directory,
                )

                verify_stage(
                    stage,
                    catalog_id,
                )

                action = "BUILT"

                total_built += 1

            else:

                verify_stage(
                    stage,
                    catalog_id,
                )

                action = "REUSE_CANDIDATE_VERIFIED"

                total_reused += 1

            report["stages"].append({
                "stage": stage.name,
                "phase": stage.phase,
                "action": action,
                "status": "PASS",
                "output": (
                    stage.directory.as_posix()
                ),
                "started_at": started,
                "completed_at": utc_now(),
            })

            print(
                f"PASS | {stage.name} | "
                f"{action}",
                flush=True,
            )

        active_stage = (
            "integrated_intelligence_release"
        )

        print(
            "\n===== INTEGRATED RELEASE VALIDATION ====="
        )

        validator = (
            IntelligenceReleaseValidator(
                catalog_id
            )
        )

        release = validator.run()

        release_id = hashlib.sha256(
            canonical_json(release)
        ).hexdigest()

        if expected_release_id is not None:

            require(
                release_id == expected_release_id,
                "Release reproduction failed. "
                f"Expected: {expected_release_id}; "
                f"actual: {release_id}. "
                "No release was published.",
            )

            print(
                "PASS | Exact release reproduction"
            )

        published = False

        if publish:

            result_id, path, existing = (
                publish_release(release)
            )

            require(
                result_id == release_id,
                "Published release identity mismatch.",
            )

            published = True

            report["release_manifest"] = str(
                path.relative_to(ROOT)
            )

            report["existing_identical_release"] = (
                existing
            )

            print(
                "Release publication: "
                + (
                    "EXISTING IDENTICAL RELEASE"
                    if existing
                    else "NEW LOCAL RELEASE"
                )
            )

        else:

            print(
                "Validation-only execution: "
                "release manifest not written."
            )

        report["stages"].append({
            "stage": active_stage,
            "status": "PASS",
        })

        report["status"] = "PASS"

        report["release_id"] = release_id

        report["published"] = published

        report["built_stages"] = total_built

        report["reused_stages"] = total_reused

        report["release_summary"] = (
            release["summary"]
        )

        print("\n===== PIPELINE SUMMARY =====")

        print(f"Built stages: {total_built}")
        print(f"Reused stages: {total_reused}")

        print(f"Release ID: {release_id}")

        for key, value in (
            release["summary"].items()
        ):

            print(
                f"{key:40s} {value:>15,}"
            )

    except BaseException as error:

        report["status"] = "FAIL"

        report["failed_stage"] = active_stage

        report["error_type"] = (
            type(error).__name__
        )

        report["error"] = str(error)

        raise

    finally:

        report["completed_at"] = utc_now()

        write_run_report(
            run_directory,
            report,
        )


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Orchestrate the selected CHARRON "
            "freight intelligence release recipe."
        )
    )

    parser.add_argument(
        "--catalog-id",
        required=True,
    )

    mode = (
        parser.add_mutually_exclusive_group(
            required=True
        )
    )

    mode.add_argument(
        "--plan",
        action="store_true",
        help=(
            "Display the execution plan "
            "without writing files."
        ),
    )

    mode.add_argument(
        "--execute",
        action="store_true",
        help=(
            "Execute missing stages and "
            "validate the integrated release."
        ),
    )

    parser.add_argument(
        "--publish",
        action="store_true",
        help=(
            "Publish the validated local "
            "release manifest."
        ),
    )

    parser.add_argument(
        "--expected-release-id",
        help=(
            "Require exact reproduction of "
            "an existing validated release."
        ),
    )

    args = parser.parse_args()

    if args.publish and not args.execute:

        parser.error(
            "--publish requires --execute"
        )

    print("===== CHARRON INTELLIGENCE PIPELINE =====")

    print(
        f"Pipeline version: "
        f"{PIPELINE_VERSION}"
    )

    print(f"Recipe: {RECIPE}")
    print(f"Catalog: {args.catalog_id}")

    print(
        f"Baseline: "
        f"{RECENT_START_YEAR}-"
        f"{BASELINE_END_YEAR}"
    )

    print(
        f"Market cutoff: "
        f"{THROUGH_YEAR}-"
        f"{THROUGH_MONTH:02d}"
    )

    print(
        "Source acquisition: DISABLED"
    )

    verify_catalog_identity(
        args.catalog_id
    )

    stages = build_stages(
        args.catalog_id
    )

    if args.plan:

        if args.expected_release_id:

            verify_expected_release(
                args.catalog_id,
                args.expected_release_id,
            )

        counts = show_plan(
            stages
        )

        require(
            counts["BLOCKED"] == 0,
            "Pipeline contains blocked stages.",
        )

        if args.expected_release_id:

            require(
                counts["BUILD"] == 0,
                "Expected release has missing stages.",
            )

        print(
            "\nPlan-only mode: "
            "no files written."
        )

    else:

        run_pipeline(
            args.catalog_id,
            stages,
            args.expected_release_id,
            args.publish,
        )

    print(
        "\n===== INTELLIGENCE PIPELINE COMPLETE ====="
    )


if __name__ == "__main__":
    main()
