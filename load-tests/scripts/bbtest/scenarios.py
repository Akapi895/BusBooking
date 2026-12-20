"""BusBooking architecture experiments. OP/LP identifiers follow ACCEPTANCE.md."""

GROUPS = {
    "core": ("S1", "S2", "S3", "S4"),
    "scalability": ("S8",),
    "supplementary": ("S5", "S6", "S7"),
}
DIAGNOSTICS = ("read", "write")
JOURNEY_LEVELS = ("normal", "high", "peak")
PAIRED_PROFILES = {
    "S1": ("normal", "high", "peak"),
    "S2": ("hotspot",),
    "S3": ("mixed",),
    "S4": tuple(f"journey-{level}" for level in JOURNEY_LEVELS),
    "S5": ("soak",),
}
SCENARIOS = {
    "S1": ("Read and booking", ["Load"], ["OP1", "OP2"], "LP1", ["ASR-03"]),
    "S2": ("Hotspot isolation", ["Concurrency"], ["OP3"], "LP2", ["ASR-01", "ASR-02"]),
    "S3": ("Read after write", ["Load", "Concurrency"], ["OP4"], "LP3", ["ASR-01", "ASR-03"]),
    "S4": ("User journey", ["Load"], ["OP1", "OP2", "OP5"], "LP4", ["ASR-01", "ASR-03"]),
    "S5": ("Sustained load", ["Endurance"], ["OP1", "OP2"], "LP5", ["ASR-01", "ASR-03"]),
    "S6": ("Capacity and overload", ["Capacity", "Stress"], ["OP1", "OP2", "OP3", "OP6"], "LP6", ["ASR-01", "ASR-03"]),
    "S7": ("Spike and recovery", ["Spike"], ["OP6"], "LP7", ["ASR-03", "ASR-05"]),
    "S8": ("Scalability", ["Scalability"], ["OP1", "OP2", "OP5", "OP6"], "LP8", ["ASR-01", "ASR-03"]),
}
# Related Phase 2 decisions for each scenario's planned observations.
# These identifiers are traceability metadata, not independent ADR verdicts.
PHASE2_ADRS = {
    "S1": ("ADR-002", "ADR-004", "ADR-008", "ADR-012"),
    "S2": ("ADR-004", "ADR-012"),
    "S3": ("ADR-002", "ADR-004", "ADR-012"),
    "S4": ("ADR-002", "ADR-004", "ADR-009", "ADR-012"),
    "S5": ("ADR-004", "ADR-012"),
    "S6": ("ADR-004", "ADR-012"),
    "S7": ("ADR-012",),
    "S8": ("ADR-002", "ADR-004", "ADR-012"),
}
LOCUST_OP = {"read": "OP1", "write": "OP2", "hotspot": "OP3", "mixed": "OP6"}


def paired_scenario(profile):
    if profile in DIAGNOSTICS:
        return "S1"
    return next((key for key, profiles in PAIRED_PROFILES.items() if profile in profiles), None)


def describe(key, *, workload=None):
    title, types, ops, load, asrs = SCENARIOS[key]
    if workload is not None:
        ops = [LOCUST_OP[workload]]
    group = next(name for name, keys in GROUPS.items() if key in keys)
    return dict(scenario=key, group=group, name=title, test_types=types, operational_profiles=ops,
                load_profile=load, asrs=asrs, phase2_adrs=list(PHASE2_ADRS[key]))
