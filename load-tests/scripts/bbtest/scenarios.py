"""BusBooking architecture experiments. OP/LP identifiers follow ACCEPTANCE.md."""

# S1-S5 are paired. S6-S7 use the Phase 2 Locust harness on a single backend.
AB_PROFILES = {
    "S1": ("read", "write", "normal", "high", "peak"),
    "S2": ("hotspot",),
    "S3": ("mixed",),
    "S4": ("journey-normal", "journey-high", "journey-peak"),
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
}
LOCUST_OP = {"read": "OP1", "write": "OP2", "hotspot": "OP3", "mixed": "OP6"}


def ab_scenario(profile):
    # Additional diagnostics are never counted towards the eleven reference pairs.
    return next((key for key, profiles in AB_PROFILES.items() if profile in profiles), None)


def describe(key, *, workload=None):
    title, types, ops, load, asrs = SCENARIOS[key]
    if workload is not None:
        ops = [LOCUST_OP[workload]]
    return dict(scenario=key, name=title, test_types=types, operational_profiles=ops,
                load_profile=load, asrs=asrs)
