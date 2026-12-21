from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import tempfile

from pathlib import Path

import numpy as np
import pandas as pd
import pyarrow.parquet as pq

from intelligence_recipe import DEFAULT_RECIPE


ROOT = Path(__file__).resolve().parents[1]

RELEASE_CONTRACT_VERSION = "1.1.0"
VALIDATOR_VERSION = "1.0.1"

MODEL_VERSION = "1.1.0"

RECENT_START_YEAR = DEFAULT_RECIPE.recent_start_year
BASELINE_END_YEAR = DEFAULT_RECIPE.baseline_end_year

EXPECTED_PRODUCTS = 79

ASSESSMENTS = {
    "agricultural_volume": (
        DEFAULT_RECIPE.assessment_version("agricultural_volume"),
        """
        annual_volume_coverage
        monthly_commodity_volume
        monthly_regional_volume
        monthly_seasonal_indices
        seasonal_profiles
        """,
    ),
    "agricultural_rates": (
        DEFAULT_RECIPE.assessment_version("agricultural_rates"),
        """
        weekly_rate_observations
        monthly_corridor_rates
        weekly_origin_availability
        monthly_origin_availability
        """,
    ),
    "structural_freight": (
        DEFAULT_RECIPE.assessment_version("structural_freight"),
        """
        state_commodity_flows
        national_commodity_flows
        state_commodity_balances
        annual_state_balances
        state_version_benchmark
        """,
    ),
    "international_gateways": (
        DEFAULT_RECIPE.assessment_version("international_gateways"),
        """
        international_gateway_flows
        international_mode_totals
        annual_gateway_totals
        waterborne_short_haul_commodities
        waterborne_short_haul_annual
        """,
    ),
    "cross_border": (
        DEFAULT_RECIPE.assessment_version("cross_border"),
        """
        monthly_port_crossings
        monthly_border_crossings
        annual_border_crossings
        port_panel_membership
        border_panel_coverage
        country_seasonal_indices
        country_seasonal_profiles
        port_seasonal_indices
        port_seasonal_profiles
        port_ytd_comparison
        country_ytd_comparison
        """,
    ),
    "market_indicators": (
        DEFAULT_RECIPE.assessment_version("market_indicators"),
        """
        market_indicator_observations
        annual_indicator_summaries
        rebased_trucking_price_indices
        matched_ytd_indicators
        indicator_reporting_coverage
        """,
    ),
    "agricultural_evidence": (
        DEFAULT_RECIPE.assessment_version("agricultural_evidence"),
        """
        agricultural_geography_crosswalk
        regional_seasonal_calendar
        matched_corridor_rates
        matched_origin_availability
        matched_agricultural_evidence
        regional_agricultural_evidence
        """,
    ),
    "cross_border_agriculture": (
        DEFAULT_RECIPE.assessment_version("cross_border_agriculture"),
        """
        agricultural_gateway_crosswalk
        monthly_district_commodity_volume
        monthly_gateway_activity
        gateway_seasonal_association
        gateway_seasonal_profiles
        annual_gateway_association
        gateway_scenario_coverage
        """,
    ),
    "directional_freight": (
        DEFAULT_RECIPE.assessment_version("directional_freight"),
        """
        corridor_commodity_directions
        annual_corridor_balance
        corridor_distance_directions
        recent_corridor_comparison
        corridor_version_benchmark
        """,
    ),
    "market_pressure": (
        DEFAULT_RECIPE.assessment_version("market_pressure"),
        """
        matched_corridor_price_changes
        matched_origin_price_changes
        monthly_rate_pressure
        rate_reporting_sensitivity
        common_corridor_cohort
        common_corridor_summary
        matched_availability_pressure
        direct_price_capacity_evidence
        monthly_price_capacity_evidence
        matched_agricultural_demand
        matched_market_indicators
        matched_border_activity
        monthly_market_pressure
        market_indicator_associations
        """,
    ),
    "seasonal_reliability": (
        DEFAULT_RECIPE.assessment_version("seasonal_reliability"),
        """
        regional_monthly_reporting
        regional_annual_coverage
        annual_seasonal_indices
        annual_peak_months
        recent_seasonal_profiles
        regional_peak_recurrence
        shipping_window_recurrence
        seasonal_validation_folds
        seasonal_validation_months
        regional_validation_summary
        seasonal_profile_sensitivity
        sparse_reporting_evidence
        """,
    ),
}


SOURCE_CONTRACTS = {
    "agricultural_volume": {
        "usda_volumes",
    },
    "agricultural_rates": {
        "usda_rates",
    },
    "structural_freight": {
        "faf5",
        "faf6",
    },
    "international_gateways": {
        "faf5",
        "faf6",
    },
    "cross_border": {
        "bts_border",
    },
    "market_indicators": {
        "bls_trucking_ppi",
        "bts_transportation",
        "eia_diesel",
    },
}


def require(condition, message):

    if not condition:
        raise RuntimeError(message)


def canonical_json(value):

    return json.dumps(
        value,
        sort_keys=True,
        separators=(",", ":"),
        ensure_ascii=False,
        allow_nan=False,
    ).encode("utf-8")


def checksum(path):

    digest = hashlib.sha256()

    with path.open("rb") as stream:

        for block in iter(
            lambda: stream.read(1024 * 1024),
            b"",
        ):
            digest.update(block)

    return digest.hexdigest()


def safe_path(value):

    relative = Path(value)

    require(
        not relative.is_absolute(),
        f"Absolute path prohibited: {value}",
    )

    require(
        ".." not in relative.parts,
        f"Parent traversal prohibited: {value}",
    )

    path = (ROOT / relative).resolve()

    require(
        path.is_relative_to(ROOT),
        f"Path outside analytical root: {value}",
    )

    require(
        path.is_file(),
        f"Required file missing: {value}",
    )

    return path


def relative_path(path):

    return path.relative_to(ROOT).as_posix()


def read_json(path):

    with path.open("r", encoding="utf-8") as stream:
        result = json.load(stream)

    require(
        isinstance(result, dict),
        f"Expected JSON object: {path}",
    )

    return result


def read_table(path, columns=None):

    return pq.read_table(
        path,
        columns=columns,
    ).to_pandas()


def methodology_version(version):

    match = re.search(
        r"v(\d+\.\d+\.\d+)$",
        version,
    )

    require(
        match is not None,
        f"Unrecognized assessment version: {version}",
    )

    return match.group(1)


class FileRegistry:

    def __init__(self):

        self.files = {}

    def register(
        self,
        value,
        role,
        expected_bytes=None,
        expected_records=None,
        expected_sha256=None,
        evidence=None,
    ):

        path = safe_path(value)

        key = relative_path(path)

        if key not in self.files:

            record = {
                "path": key,
                "bytes": path.stat().st_size,
                "sha256": checksum(path),
                "roles": [],
                "verified_against": [],
            }

            if path.suffix == ".parquet":

                parquet = pq.ParquetFile(path)

                record["records"] = (
                    parquet.metadata.num_rows
                )

                record["schema"] = [
                    {
                        "name": field.name,
                        "type": str(field.type),
                        "nullable": field.nullable,
                    }
                    for field in parquet.schema_arrow
                ]

            self.files[key] = record

        record = self.files[key]

        if role not in record["roles"]:
            record["roles"].append(role)

        if expected_bytes is not None:

            require(
                record["bytes"] == int(expected_bytes),
                f"File size mismatch: {key}",
            )

        if expected_records is not None:

            require(
                record.get("records")
                == int(expected_records),
                f"Record count mismatch: {key}",
            )

        if expected_sha256 is not None:

            require(
                isinstance(expected_sha256, str)
                and re.fullmatch(
                    r"[0-9a-f]{64}",
                    expected_sha256,
                ) is not None,
                f"Invalid declared checksum: {key}",
            )

            require(
                record["sha256"] == expected_sha256,
                f"SHA-256 mismatch: {key}",
            )

            label = evidence or role

            if label not in record["verified_against"]:

                record["verified_against"].append(
                    label
                )

        return record

    def verify_unchanged(self):

        for key, record in self.files.items():

            path = safe_path(key)

            require(
                path.stat().st_size == record["bytes"],
                f"File changed during validation: {key}",
            )

            require(
                checksum(path) == record["sha256"],
                f"File changed during validation: {key}",
            )

    def inventory(self):

        results = []

        for key in sorted(self.files):

            record = dict(self.files[key])

            record["roles"] = sorted(
                record["roles"]
            )

            record["verified_against"] = sorted(
                record["verified_against"]
            )

            record["checksum_status"] = (
                "verified_against_declared_checksum"
                if record["verified_against"]
                else "observed_at_release_validation"
            )

            results.append(record)

        return results


class IntelligenceReleaseValidator:

    def __init__(self, catalog_id):

        require(
            re.fullmatch(
                r"[0-9a-f]{64}",
                catalog_id,
            ) is not None,
            "Invalid catalog identifier.",
        )

        self.catalog_id = catalog_id

        self.catalog_path = (
            Path("processed/catalog")
            / catalog_id
            / "source_catalog.json"
        )

        self.validation_path = (
            Path("results/validation")
            / catalog_id
            / "analytical_validation.json"
        )

        self.assessment_root = (
            Path("results/assessments")
            / catalog_id
        )

        self.registry = FileRegistry()

        self.checks = []
        self.source_releases = {}
        self.source_artifacts = {}

        self.fact_records = {}
        self.fact_paths = {}

        self.dimension_paths = {}
        self.dimension_counts = {}

        self.assessment_manifests = {}
        self.products = {}

        self.raw_paths = set()
        self.allowed_dependencies = set()

    def passed(self, name, details=None):

        result = {
            "check": name,
            "status": "PASS",
        }

        if details is not None:
            result["details"] = details

        self.checks.append(result)

        print(f"PASS | {name}")

    def product_path(
        self,
        assessment,
        product,
    ):

        return self.products[
            (assessment, product)
        ]["path"]

    def product(
        self,
        assessment,
        product,
        columns=None,
    ):

        return read_table(
            safe_path(
                self.product_path(
                    assessment,
                    product,
                )
            ),
            columns=columns,
        )

    def product_count(
        self,
        assessment,
        product,
    ):

        return self.products[
            (assessment, product)
        ]["records"]

    def validate_catalog(self):

        print("\n===== VALIDATE SOURCE CATALOG =====")

        record = self.registry.register(
            self.catalog_path,
            "source_catalog",
        )

        self.allowed_dependencies.add(
            record["path"]
        )

        catalog = read_json(
            safe_path(self.catalog_path)
        )

        require(
            catalog["catalog_id"]
            == self.catalog_id,
            "Catalog identifier mismatch.",
        )

        require(
            catalog["model_version"]
            == MODEL_VERSION,
            "Unsupported analytical model version.",
        )

        require(
            catalog["analytical_start_year"] == DEFAULT_RECIPE.historical_start_year,
            "Unexpected historical start year.",
        )

        expected_sources = set().union(
            *SOURCE_CONTRACTS.values()
        )

        for source in catalog["sources"]:

            source_key = source["source_key"]

            release_id = source["source_release_id"]

            require(
                source_key
                not in self.source_releases,
                f"Duplicate source: {source_key}",
            )

            self.source_releases[
                source_key
            ] = release_id

            artifacts = []

            for artifact in source["artifacts"]:

                record = self.registry.register(
                    artifact["path"],
                    "raw_source_artifact",
                    expected_bytes=artifact["bytes"],
                    expected_sha256=artifact["sha256"],
                    evidence=(
                        f"source_catalog:{source_key}"
                    ),
                )

                self.raw_paths.add(
                    record["path"]
                )

                self.allowed_dependencies.add(
                    record["path"]
                )

                artifacts.append({
                    "path": record["path"],
                    "role": artifact["role"],
                })

            self.source_artifacts[
                source_key
            ] = artifacts

        require(
            set(self.source_releases)
            == expected_sources,
            "Unexpected source catalog membership.",
        )

        require(
            len(set(self.source_releases.values()))
            == len(self.source_releases),
            "Duplicate source release identifier.",
        )

        self.passed(
            "Source catalog identity and membership",
            {
                "sources": len(
                    self.source_releases
                ),
            },
        )

        self.passed(
            "Raw source artifact checksums",
            {
                "physical_files": len(
                    self.raw_paths
                ),
            },
        )

    def validate_normalization(self):

        print(
            "\n===== VALIDATE NORMALIZED "
            "ANALYTICAL MODEL ====="
        )

        self.registry.register(
            self.validation_path,
            "normalization_validation_report",
        )

        report = read_json(
            safe_path(self.validation_path)
        )

        require(
            report["status"] == "PASS",
            "Normalization validation did not pass.",
        )

        require(
            report["catalog_id"] == self.catalog_id,
            "Normalization catalog mismatch.",
        )

        require(
            report["model_version"] == MODEL_VERSION,
            "Normalization model version mismatch.",
        )

        for fact in report["fact_files"]:

            require(
                fact["status"] == "PASS",
                f"Unvalidated fact file: {fact['file']}",
            )

            path = Path(fact["file"])

            expected_root = (
                Path("processed/facts")
                / self.catalog_id
            )

            require(
                path.is_relative_to(expected_root),
                f"Fact outside selected catalog: {path}",
            )

            record = self.registry.register(
                path,
                "normalized_fact",
                expected_bytes=fact["bytes"],
                expected_records=fact["records"],
                expected_sha256=fact["sha256"],
                evidence="normalization_validation",
            )

            require(
                path.stem not in self.fact_records,
                f"Duplicate physical fact: {path.stem}",
            )

            self.fact_records[
                path.stem
            ] = record["records"]

            self.fact_paths[
                path.stem
            ] = record["path"]

            self.allowed_dependencies.add(
                record["path"]
            )

        actual_paths = {
            relative_path(path.resolve())
            for path in (
                ROOT / "processed/facts"
                / self.catalog_id
            ).rglob("*.parquet")
        }

        require(
            actual_paths
            == set(self.fact_paths.values()),
            "Normalized physical fact inventory mismatch.",
        )

        require(
            sum(self.fact_records.values())
            == report["total_fact_records"],
            "Normalized fact record reconciliation failed.",
        )

        require(
            all(
                row["status"] == "PASS"
                for row in report["faf_reconciliation"]
            ),
            "FAF reconciliation did not pass.",
        )

        self.normalization_report = report

        self.passed(
            "Normalized fact integrity",
            {
                "physical_files": len(
                    self.fact_records
                ),
                "records": sum(
                    self.fact_records.values()
                ),
            },
        )

    def validate_dimensions(self):

        print("\n===== VALIDATE REFERENCE DIMENSIONS =====")

        catalog = self.catalog_id

        dimensions = {
            "dim_source_release": (
                Path("processed/catalog")
                / catalog
                / "dim_source_release.parquet",
                "source_release_id",
            ),
            "dim_geography": (
                Path("processed/reference")
                / catalog
                / "dim_geography.parquet",
                "geography_id",
            ),
            "dim_commodity": (
                Path("processed/reference")
                / catalog
                / "dim_commodity.parquet",
                "commodity_id",
            ),
            "dim_indicator": (
                Path("processed/indicator")
                / catalog
                / "dim_indicator.parquet",
                "indicator_id",
            ),
        }

        expected_counts = (
            self.normalization_report[
                "dimension_counts"
            ]
        )

        identifier_sets = {}

        for name, (
            path,
            identifier,
        ) in dimensions.items():

            record = self.registry.register(
                path,
                "reference_dimension",
                expected_records=expected_counts[name],
            )

            values = read_table(
                safe_path(path),
                columns=[identifier],
            )[identifier]

            require(
                values.notna().all(),
                f"Null dimension identifier: {name}",
            )

            require(
                values.is_unique,
                f"Duplicate dimension identifier: {name}",
            )

            identifier_sets[name] = set(values)

            self.dimension_paths[
                name
            ] = record["path"]

            self.dimension_counts[
                name
            ] = len(values)

            self.allowed_dependencies.add(
                record["path"]
            )

        require(
            identifier_sets["dim_source_release"]
            == set(self.source_releases.values()),
            "Source release dimension mismatch.",
        )

        self.identifier_sets = identifier_sets

        self.passed(
            "Reference dimension counts and identities",
            self.dimension_counts,
        )

    def validate_assessments(self):

        print("\n===== VALIDATE ASSESSMENT INVENTORY =====")

        for assessment, (
            version,
            names,
        ) in ASSESSMENTS.items():

            directory = (
                self.assessment_root
                / assessment
                / version
            )

            manifest_path = (
                directory / "manifest.json"
            )

            record = self.registry.register(
                manifest_path,
                "assessment_manifest",
            )

            self.allowed_dependencies.add(
                record["path"]
            )

            manifest = read_json(
                safe_path(manifest_path)
            )

            require(
                manifest["catalog_id"]
                == self.catalog_id,
                f"Assessment catalog mismatch: {assessment}",
            )

            require(
                manifest["methodology_version"]
                == methodology_version(version),
                f"Methodology mismatch: {assessment}",
            )

            require(
                manifest.get(
                    "assessment",
                    assessment,
                ) == assessment,
                f"Assessment identity mismatch: {assessment}",
            )

            require(
                bool(manifest["limitations"]),
                f"Missing limitations: {assessment}",
            )

            if assessment in SOURCE_CONTRACTS:

                expected_releases = {
                    self.source_releases[key]
                    for key in SOURCE_CONTRACTS[
                        assessment
                    ]
                }

                require(
                    set(manifest["source_release_ids"])
                    == expected_releases,
                    f"Source release mismatch: {assessment}",
                )

            expected_names = set(names.split())

            declared = manifest["products"]

            declared_names = {
                item["name"]
                for item in declared
            }

            require(
                len(declared) == len(declared_names),
                f"Duplicate declared product: {assessment}",
            )

            require(
                declared_names == expected_names,
                f"Unexpected product membership: {assessment}",
            )

            actual_files = {
                path.name
                for path in (
                    ROOT / directory
                ).glob("*.parquet")
            }

            expected_files = {
                f"{name}.parquet"
                for name in expected_names
            }

            require(
                actual_files == expected_files,
                f"Physical product mismatch: {assessment}",
            )

            product_paths = []

            for item in declared:

                name = item["name"]

                require(
                    item["file"]
                    == f"{name}.parquet",
                    f"Unexpected product filename: {name}",
                )

                if assessment not in SOURCE_CONTRACTS:

                    require(
                        bool(item.get("sha256")),
                        f"Missing product checksum: {name}",
                    )

                record = self.registry.register(
                    directory / item["file"],
                    "assessment_product",
                    expected_bytes=item["bytes"],
                    expected_records=item["records"],
                    expected_sha256=item.get(
                        "sha256"
                    ),
                    evidence=(
                        f"assessment_manifest:{assessment}"
                    ),
                )

                self.products[
                    (assessment, name)
                ] = record

                self.allowed_dependencies.add(
                    record["path"]
                )

                product_paths.append(
                    record["path"]
                )

            self.assessment_manifests[
                assessment
            ] = {
                "version": version,
                "path": manifest_path.as_posix(),
                "manifest": manifest,
                "products": sorted(product_paths),
            }

            print(
                f"PASS | {assessment:30s}"
                f" {len(declared):>3} products"
            )

        require(
            len(self.products) == EXPECTED_PRODUCTS,
            "Unexpected release product count.",
        )

        self.passed(
            "Selected assessment product inventory",
            {
                "assessments": len(
                    self.assessment_manifests
                ),
                "products": len(
                    self.products
                ),
            },
        )

    def expected_dependencies(self):

        def product(assessment, name):

            return self.product_path(
                assessment,
                name,
            )

        def manifest(assessment):

            return self.assessment_manifests[
                assessment
            ]["path"]

        geography = self.dimension_paths[
            "dim_geography"
        ]

        pressure_sources = {
            (
                "agricultural_rates",
                "monthly_corridor_rates",
            ),
            (
                "agricultural_rates",
                "monthly_origin_availability",
            ),
            (
                "agricultural_volume",
                "monthly_regional_volume",
            ),
            (
                "market_indicators",
                "market_indicator_observations",
            ),
            (
                "cross_border",
                "monthly_port_crossings",
            ),
        }

        pressure_dependencies = set()

        for assessment, name in pressure_sources:

            pressure_dependencies.add(
                product(assessment, name)
            )

            pressure_dependencies.add(
                manifest(assessment)
            )

        volume_artifacts = {
            item["path"]
            for item in self.source_artifacts[
                "usda_volumes"
            ]
            if item["role"] == "data"
        }

        return {
            "agricultural_evidence": {
                geography,
                product(
                    "agricultural_rates",
                    "weekly_rate_observations",
                ),
                product(
                    "agricultural_rates",
                    "weekly_origin_availability",
                ),
                product(
                    "agricultural_volume",
                    "seasonal_profiles",
                ),
            },
            "cross_border_agriculture": {
                geography,
                self.catalog_path.as_posix(),
                product(
                    "cross_border",
                    "monthly_port_crossings",
                ),
                *volume_artifacts,
            },
            "directional_freight": {
                product(
                    "structural_freight",
                    "state_commodity_flows",
                ),
                manifest(
                    "structural_freight"
                ),
            },
            "market_pressure": (
                pressure_dependencies
            ),
            "seasonal_reliability": {
                product(
                    "agricultural_volume",
                    "monthly_regional_volume",
                ),
                manifest(
                    "agricultural_volume"
                ),
            },
        }

    def validate_dependencies(self):

        print("\n===== VALIDATE ASSESSMENT DEPENDENCIES =====")

        expected = self.expected_dependencies()

        for assessment, definition in (
            self.assessment_manifests.items()
        ):

            manifest = definition["manifest"]

            records = manifest.get(
                "dependencies",
                manifest.get("inputs", []),
            )

            if isinstance(records, dict):

                records = list(
                    records.values()
                )

            require(
                isinstance(records, list),
                f"Unsupported dependency format: {assessment}",
            )

            observed = set()

            for dependency in records:

                path = dependency["path"]

                require(
                    path in self.allowed_dependencies,
                    f"Unselected dependency: {path}",
                )

                record = self.registry.register(
                    path,
                    "assessment_dependency",
                    expected_records=dependency.get(
                        "records"
                    ),
                    expected_sha256=dependency["sha256"],
                    evidence=(
                        f"dependency:{assessment}"
                    ),
                )

                observed.add(
                    record["path"]
                )

                if "manifest" in dependency:

                    upstream = dependency["manifest"]

                    require(
                        upstream
                        in self.allowed_dependencies,
                        f"Unselected manifest: {upstream}",
                    )

                    record = self.registry.register(
                        upstream,
                        "upstream_assessment_manifest",
                        expected_sha256=dependency[
                            "manifest_sha256"
                        ],
                        evidence=(
                            f"dependency:{assessment}"
                        ),
                    )

                    observed.add(
                        record["path"]
                    )

            require(
                observed
                == expected.get(assessment, set()),
                f"Dependency membership mismatch: {assessment}",
            )

            definition["dependencies"] = sorted(
                observed
            )

            print(
                f"PASS | {assessment:30s}"
                f" {len(observed):>3} dependencies"
            )

        self.passed(
            "Selected upstream dependency integrity"
        )

    def validate_temporal_contract(self):

        print("\n===== VALIDATE TEMPORAL CONTRACT =====")

        expected = {
            "agricultural_volume": (
                "recent_start_year",
                "baseline_end_year",
            ),
            "cross_border": (
                "recent_start_year",
                "baseline_end_year",
            ),
            "agricultural_evidence": (
                "baseline_start_year",
                "baseline_end_year",
            ),
            "cross_border_agriculture": (
                "baseline_start_year",
                "baseline_end_year",
            ),
            "market_pressure": (
                "baseline_start_year",
                "baseline_end_year",
            ),
            "seasonal_reliability": (
                "recent_start_year",
                "baseline_end_year",
            ),
        }

        for assessment, (
            start_key,
            end_key,
        ) in expected.items():

            manifest = self.assessment_manifests[
                assessment
            ]["manifest"]

            parameters = manifest.get(
                "parameters",
                manifest,
            )

            start = parameters.get(
                start_key,
                manifest.get(start_key),
            )

            end = parameters.get(
                end_key,
                manifest.get(end_key),
            )

            require(
                start == RECENT_START_YEAR
                and end == BASELINE_END_YEAR,
                f"Baseline mismatch: {assessment}",
            )

        pressure = self.assessment_manifests[
            "market_pressure"
        ]["manifest"]["parameters"]

        require(
            pressure["through_year"] == DEFAULT_RECIPE.market_through_year
            and pressure["through_month"] == DEFAULT_RECIPE.market_through_month,
            "Unexpected market pressure cutoff.",
        )

        structural = self.assessment_manifests[
            "directional_freight"
        ]["manifest"]["parameters"]

        require(
            structural["reference_dataset"] == DEFAULT_RECIPE.structural_reference_dataset
            and structural["benchmark_dataset"] == DEFAULT_RECIPE.structural_benchmark_dataset
            and structural["benchmark_year"] == DEFAULT_RECIPE.structural_benchmark_year
            and structural["recent_start_year"] == DEFAULT_RECIPE.structural_recent_start_year
            and structural["recent_end_year"] == DEFAULT_RECIPE.structural_recent_end_year,
            "Structural comparison contract mismatch.",
        )

        indicators = self.assessment_manifests[
            "market_indicators"
        ]["manifest"]

        require(
            indicators["price_reference_year"]
            == DEFAULT_RECIPE.price_reference_year,
            "Price reference year mismatch.",
        )

        for assessment in [
            "agricultural_evidence",
            "seasonal_reliability",
        ]:

            parameters = self.assessment_manifests[
                assessment
            ]["manifest"]["parameters"]

            require(
                parameters["minimum_baseline_years"]
                == DEFAULT_RECIPE.minimum_baseline_years,
                f"Minimum baseline year mismatch: {assessment}",
            )

        self.passed(
            "Compatible baseline and reporting periods"
        )

    def validate_source_counts(self):

        print("\n===== RECONCILE SOURCE RECORD COUNTS =====")

        records = self.fact_records

        manifest = {
            key: value["manifest"]
            for key, value in (
                self.assessment_manifests.items()
            )
        }

        expected = {
            "agricultural_volume": (
                records["fact_agricultural_volume"]
            ),
            "agricultural_rates": (
                records["fact_agricultural_rate"]
            ),
            "structural_freight": (
                records["fact_freight_flow_faf5"]
                + records["fact_freight_flow_faf6"]
            ),
            "market_indicators": (
                records["fact_fuel_price"]
                + records[
                    "fact_transportation_indicator"
                ]
                + records[
                    "fact_trucking_price_index"
                ]
            ),
        }

        for assessment, count in expected.items():

            require(
                manifest[assessment][
                    "source_records"
                ] == count,
                f"Source count mismatch: {assessment}",
            )

        require(
            self.product_count(
                "agricultural_rates",
                "weekly_rate_observations",
            )
            == expected["agricultural_rates"],
            "Weekly rate record mismatch.",
        )

        require(
            self.product_count(
                "market_indicators",
                "market_indicator_observations",
            )
            == expected["market_indicators"],
            "Market observation count mismatch.",
        )

        self.passed(
            "Assessment and normalized source counts"
        )

    def compare_totals(
        self,
        first,
        second,
        keys,
        first_metric,
        second_metric,
        description,
        weight=False,
    ):

        left = first.groupby(
            keys,
            dropna=False,
        )[first_metric].sum(
            min_count=1
        ).sort_index()

        right = second.groupby(
            keys,
            dropna=False,
        )[second_metric].sum(
            min_count=1
        ).sort_index()

        require(
            left.index.equals(right.index),
            f"Reconciliation grain mismatch: {description}",
        )

        if weight:

            matches = np.allclose(
                left.to_numpy(dtype=float),
                right.to_numpy(dtype=float),
                rtol=1e-10,
                atol=0.01,
                equal_nan=True,
            )

        else:

            matches = left.equals(
                right.astype(left.dtype)
            )

        require(
            matches,
            f"Reconciliation failed: {description}",
        )

        self.passed(
            description,
            {
                "groups": len(left),
            },
        )

    def reconcile_agricultural_volume(self):

        print("\n===== RECONCILE AGRICULTURAL VOLUME =====")

        detail = self.product(
            "agricultural_volume",
            "monthly_commodity_volume",
        )

        regional = self.product(
            "agricultural_volume",
            "monthly_regional_volume",
        )

        regions = regional.loc[
            regional["scope"] == "region"
        ]

        overall = regional.loc[
            regional["scope"] == "all_reported"
        ]

        require(
            not regions.duplicated([
                "region_id",
                "year",
                "month",
            ]).any(),
            "Duplicate regional volume grain.",
        )

        require(
            not overall.duplicated([
                "year",
                "month",
            ]).any(),
            "Duplicate overall volume grain.",
        )

        self.compare_totals(
            detail,
            regions,
            ["region_id", "year", "month"],
            "reported_short_tons",
            "reported_short_tons",
            "Commodity-to-region volume",
            weight=True,
        )

        self.compare_totals(
            regions,
            overall,
            ["year", "month"],
            "reported_short_tons",
            "reported_short_tons",
            "Region-to-overall volume",
            weight=True,
        )

        self.compare_totals(
            detail,
            regions,
            ["region_id", "year", "month"],
            "records",
            "records",
            "Agricultural source record aggregation",
        )

        declared_tons = (
            self.assessment_manifests[
                "agricultural_volume"
            ]["manifest"]["reported_short_tons"]
        )

        require(
            np.isclose(
                overall["reported_short_tons"].sum(),
                declared_tons,
                rtol=1e-10,
                atol=0.01,
            ),
            "Agricultural manifest tonnage mismatch.",
        )

        self.passed(
            "Agricultural reported weight",
            {
                "short_tons": float(
                    declared_tons
                ),
            },
        )

    def reconcile_structural_freight(self):

        print("\n===== RECONCILE STRUCTURAL FREIGHT =====")

        keys = [
            "dataset",
            "year",
            "trade_type_code",
        ]

        columns = keys + [
            "short_tons",
            "source_records",
        ]

        flows = self.product(
            "structural_freight",
            "state_commodity_flows",
            columns=columns + [
                "faf_version",
                "movement_scope",
            ],
        )

        national = self.product(
            "structural_freight",
            "national_commodity_flows",
            columns=columns,
        )

        gateways = self.product(
            "international_gateways",
            "international_gateway_flows",
            columns=columns,
        )

        for metric in [
            "short_tons",
            "source_records",
        ]:

            self.compare_totals(
                flows,
                national,
                keys,
                metric,
                metric,
                f"State-to-national structural {metric}",
                weight=(
                    metric == "short_tons"
                ),
            )

            self.compare_totals(
                flows.loc[
                    flows["trade_type_code"].isin([
                        2, 3,
                    ])
                ],
                gateways,
                keys,
                metric,
                metric,
                f"Structural-to-gateway {metric}",
                weight=(
                    metric == "short_tons"
                ),
            )

        normalized = pd.DataFrame(
            self.normalization_report[
                "faf_reconciliation"
            ]
        )

        normalized["short_tons"] = (
            normalized[
                "weight_thousand_short_tons"
            ] * 1000
        )

        self.compare_totals(
            flows,
            normalized,
            ["faf_version", "year"],
            "short_tons",
            "short_tons",
            "Structural-to-normalized FAF weight",
            weight=True,
        )

        directional = self.product(
            "directional_freight",
            "corridor_commodity_directions",
            columns=keys + [
                "total_tons",
            ],
        )

        interstate = flows.loc[
            flows["movement_scope"] == "Interstate"
        ]

        self.compare_totals(
            interstate,
            directional,
            keys,
            "short_tons",
            "total_tons",
            "Interstate directional commodity weight",
            weight=True,
        )

        balances = self.product(
            "directional_freight",
            "annual_corridor_balance",
            columns=keys + [
                "total_tons",
            ],
        )

        self.compare_totals(
            directional,
            balances,
            keys,
            "total_tons",
            "total_tons",
            "Directional commodity-to-corridor weight",
            weight=True,
        )

    def reconcile_border_activity(self):

        print("\n===== RECONCILE BORDER ACTIVITY =====")

        keys = [
            "month_start",
            "port_geography_id",
            "border_country_code",
            "crossing_measure",
            "direction",
            "source_release_id",
        ]

        columns = keys + [
            "crossing_count",
        ]

        observed = self.product(
            "cross_border",
            "monthly_port_crossings",
            columns=columns,
        )

        source = read_table(
            safe_path(
                self.fact_paths[
                    "fact_border_crossing"
                ]
            ),
            columns=columns,
        )

        require(
            observed["direction"]
            .eq("inbound").all(),
            "Unexpected border direction.",
        )

        require(
            observed["crossing_measure"].nunique()
            == 1,
            "Unexpected crossing measure membership.",
        )

        selected_measure = (
            observed["crossing_measure"].iloc[0]
        )

        source = source.loc[
            source["direction"].eq("inbound")
            & source["crossing_measure"].eq(
                selected_measure
            )
        ].copy()

        for frame in [
            observed,
            source,
        ]:

            frame["month_start"] = pd.to_datetime(
                frame["month_start"]
            )

            require(
                not frame.duplicated(keys).any(),
                "Duplicate border observation grain.",
            )

        pd.testing.assert_frame_equal(
            observed.sort_values(keys)
            .reset_index(drop=True),
            source.sort_values(keys)
            .reset_index(drop=True),
            check_dtype=False,
            check_exact=True,
        )

        self.passed(
            "Inbound truck observations against normalized facts",
            {
                "records": len(observed),
                "crossings": float(
                    observed["crossing_count"].sum()
                ),
            },
        )

    def validate_seasonal_coverage(self):

        print("\n===== VALIDATE SEASONAL COVERAGE =====")

        geography = read_table(
            safe_path(
                self.dimension_paths[
                    "dim_geography"
                ]
            )
        )

        regions = set(
            geography.loc[
                geography["geography_system"]
                .eq("USDA_VOLUME")
                & geography["geography_type"]
                .eq("agricultural_region"),
                "name",
            ]
        )

        profiles = self.product(
            "seasonal_reliability",
            "recent_seasonal_profiles",
            columns=[
                "region",
                "month",
            ],
        )

        expected_calendar = {
            (region, month)
            for region in regions
            for month in range(1, 13)
        }

        actual_calendar = set(
            profiles.itertuples(
                index=False,
                name=None,
            )
        )

        require(
            len(profiles) == len(actual_calendar)
            and actual_calendar == expected_calendar,
            "Incomplete seasonal profile calendar.",
        )

        monthly = self.product(
            "seasonal_reliability",
            "regional_monthly_reporting",
            columns=[
                "region",
                "year",
                "month",
            ],
        )

        expected_reporting = {
            (region, year, month)
            for region in regions
            for year in range(
                DEFAULT_RECIPE.historical_start_year,
                BASELINE_END_YEAR + 1,
            )
            for month in range(1, 13)
        }

        actual_reporting = set(
            monthly.itertuples(
                index=False,
                name=None,
            )
        )

        require(
            len(monthly) == len(actual_reporting)
            and actual_reporting == expected_reporting,
            "Incomplete seasonal reporting calendar.",
        )

        evidence = self.product(
            "agricultural_evidence",
            "regional_agricultural_evidence",
            columns=[
                "analytical_region",
            ],
        )

        require(
            evidence["analytical_region"].is_unique
            and set(
                evidence["analytical_region"]
            ) == regions,
            "Agricultural evidence region mismatch.",
        )

        self.passed(
            "Complete agricultural geographic coverage",
            {
                "regions": len(regions),
                "calendar_cells": len(profiles),
                "reporting_cells": len(monthly),
            },
        )

    def validate_product_references(self):

        print("\n===== VALIDATE PRODUCT REFERENCES =====")

        dimensions = {
            "geography_id": (
                "dim_geography"
            ),
            "commodity_id": (
                "dim_commodity"
            ),
            "indicator_id": (
                "dim_indicator"
            ),
            "source_release_id": (
                "dim_source_release"
            ),
        }

        checked_fields = 0

        for record in self.products.values():

            fields = {}

            for field in record["schema"]:

                name = field["name"]

                if name in dimensions:

                    fields[name] = dimensions[name]

                elif name.endswith(
                    "_geography_id"
                ):

                    fields[name] = "dim_geography"

            if not fields:
                continue

            table = read_table(
                safe_path(
                    record["path"]
                ),
                columns=list(fields),
            )

            for field, dimension in fields.items():

                values = set(
                    table[field].dropna().unique()
                )

                unresolved = (
                    values
                    - self.identifier_sets[
                        dimension
                    ]
                )

                require(
                    not unresolved,
                    f"Unknown identifiers in "
                    f"{record['path']}:{field}: "
                    f"{sorted(unresolved)[:5]}",
                )

                checked_fields += 1

        self.passed(
            "Product dimension reference membership",
            {
                "fields_checked": checked_fields,
            },
        )

    def capture_source_code(self):

        print("\n===== CAPTURE VALIDATOR AND SOURCE IDENTITY =====")

        paths = [
            Path("scripts")
            / f"assess_{assessment}.py"
            for assessment in ASSESSMENTS
        ]

        paths.append(
            Path("scripts")
            / "validate_intelligence_release.py"
        )

        paths.append(
            Path("scripts")
            / "intelligence_recipe.py"
        )

        for path in paths:

            self.registry.register(
                path,
                "observed_source_code",
            )

        self.passed(
            "Observed assessment and validator code hashes"
        )

    def build_release(self):

        assessment_inventory = []

        for assessment, definition in (
            self.assessment_manifests.items()
        ):

            manifest = definition["manifest"]

            assessment_inventory.append({
                "assessment": assessment,
                "version": definition["version"],
                "methodology_version": (
                    manifest["methodology_version"]
                ),
                "manifest": definition["path"],
                "products": definition["products"],
                "dependencies": (
                    definition["dependencies"]
                ),
                "parameters": manifest.get(
                    "parameters",
                    {},
                ),
                "limitations": manifest[
                    "limitations"
                ],
            })

        product_records = list(
            self.products.values()
        )

        inventory = self.registry.inventory()

        return {
            "release_contract_version": (
                RELEASE_CONTRACT_VERSION
            ),
            "validator_version": VALIDATOR_VERSION,
            "catalog_id": self.catalog_id,
            "model_version": MODEL_VERSION,
            "recipe": {
                "fingerprint": DEFAULT_RECIPE.fingerprint(),
                **DEFAULT_RECIPE.snapshot(),
            },
            "status": "PASS",
            "baseline": {
                "start_year": RECENT_START_YEAR,
                "end_year": BASELINE_END_YEAR,
            },
            "source_releases": (
                self.source_releases
            ),
            "summary": {
                "assessment_modules": len(
                    self.assessment_manifests
                ),
                "analytical_products": len(
                    product_records
                ),
                "analytical_product_rows": sum(
                    record["records"]
                    for record in product_records
                ),
                "analytical_product_bytes": sum(
                    record["bytes"]
                    for record in product_records
                ),
                "normalized_fact_records": sum(
                    self.fact_records.values()
                ),
                "products_with_verified_checksums": sum(
                    bool(
                        record["verified_against"]
                    )
                    for record in product_records
                ),
                "products_with_observed_checksums": sum(
                    not record["verified_against"]
                    for record in product_records
                ),
            },
            "assessments": assessment_inventory,
            "checks": self.checks,
            "files": inventory,
            "limitations": [
                "The release contains overlapping "
                "analytical products, not unique shipments.",

                "Checksums observed during release "
                "validation do not establish prior "
                "historical file integrity.",

                "Observed source code hashes do not "
                "independently prove which exact code "
                "generated earlier products.",

                "Existing normalization validation "
                "is verified, not fully recomputed.",

                "All product schemas are captured; "
                "semantic schema and grain validation "
                "is limited to implemented checks.",

                "Product-specific analytical limitations "
                "remain applicable.",

                "FAF versions are independent estimates "
                "and must not be summed across versions.",

                "Overlapping gateway mapping scenarios "
                "must not be summed.",

                "No prospective freight forecast or "
                "composite opportunity score is established.",

                "The release is a local validation "
                "manifest, not an application publication.",
            ],
        }

    def run(self):

        self.validate_catalog()

        self.validate_normalization()

        self.validate_dimensions()

        self.validate_assessments()

        self.validate_dependencies()

        self.validate_temporal_contract()

        self.validate_source_counts()

        self.reconcile_agricultural_volume()

        self.reconcile_structural_freight()

        self.reconcile_border_activity()

        self.validate_seasonal_coverage()

        self.validate_product_references()

        self.capture_source_code()

        print("\n===== FINAL INTEGRITY VERIFICATION =====")

        self.registry.verify_unchanged()

        self.passed(
            "Registered files unchanged during validation"
        )

        return self.build_release()


def publish_release(release):

    release_id = hashlib.sha256(
        canonical_json(release)
    ).hexdigest()

    document = {
        "release_id": release_id,
        **release,
    }

    directory = (
        ROOT
        / "results/releases"
        / release["catalog_id"]
    )

    directory.mkdir(
        parents=True,
        exist_ok=True,
    )

    destination = (
        directory
        / f"{release_id}.json"
    )

    payload = (
        json.dumps(
            document,
            indent=2,
            sort_keys=True,
            ensure_ascii=False,
            allow_nan=False,
        ) + "\n"
    ).encode("utf-8")

    if destination.exists():

        require(
            destination.read_bytes()
            == payload,
            "Existing release manifest differs.",
        )

        return release_id, destination, True

    temporary = None

    try:

        with tempfile.NamedTemporaryFile(
            dir=directory,
            prefix=".release-",
            suffix=".tmp",
            delete=False,
        ) as stream:

            temporary = Path(stream.name)

            stream.write(payload)

            stream.flush()

            os.fsync(stream.fileno())

        try:

            os.link(
                temporary,
                destination,
            )

        except FileExistsError:

            require(
                destination.read_bytes()
                == payload,
                "Concurrent release manifest differs.",
            )

            return release_id, destination, True

    finally:

        if temporary is not None:

            temporary.unlink(
                missing_ok=True
            )

    return release_id, destination, False


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Validate a selected CHARRON freight "
            "market intelligence release."
        )
    )

    parser.add_argument(
        "--catalog-id",
        required=True,
    )

    parser.add_argument(
        "--validate-only",
        action="store_true",
        help=(
            "Run all checks without writing "
            "a release manifest."
        ),
    )

    args = parser.parse_args()

    print("===== CHARRON INTELLIGENCE RELEASE VALIDATION =====")

    print(
        f"Validator version: "
        f"{VALIDATOR_VERSION}"
    )

    print(f"Catalog: {args.catalog_id}")

    validator = IntelligenceReleaseValidator(
        args.catalog_id
    )

    release = validator.run()

    print("\n===== RELEASE SUMMARY =====")

    for key, value in release["summary"].items():

        print(
            f"{key:40s} {value:>15,}"
        )

    release_id = hashlib.sha256(
        canonical_json(release)
    ).hexdigest()

    print(f"\nRelease ID: {release_id}")

    if args.validate_only:

        print(
            "\nValidation-only mode: "
            "no release manifest written."
        )

    else:

        release_id, path, existing = (
            publish_release(release)
        )

        print(
            "Release status: "
            + (
                "EXISTING IDENTICAL RELEASE"
                if existing
                else "PUBLISHED LOCAL MANIFEST"
            )
        )

        print(f"Manifest: {path}")

    print(
        "\n===== INTELLIGENCE RELEASE "
        "VALIDATION COMPLETE ====="
    )


if __name__ == "__main__":
    main()
