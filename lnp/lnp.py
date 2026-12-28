"""Runs the load tests of one phase. Needs Python 3.11+ and Docker, nothing else.

    python lnp/lnp.py up               start the app and its databases, with the limits of the phase
    python lnp/lnp.py seed             replace the test data
    python lnp/lnp.py run journey      a few users, as in real life
    python lnp/lnp.py run capacity     more and more requests, until the app can't keep up
    python lnp/lnp.py results          all runs so far, to compare before and after
    python lnp/lnp.py compose logs app any other docker compose command
    python lnp/lnp.py down             stop; the data stays (--volumes deletes it)

A phase with [steps] tries several settings, one after the other. "up --step 1" applies one.
"""

import argparse
import csv
import json
import math
import os
import random
import subprocess
import sys
import threading
import time
import tomllib
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime
from pathlib import Path

LNP = Path(__file__).resolve().parent
ROOT = LNP.parent
RESULTS = LNP / "results"
# What "up" has applied, so that a test records the settings that it really ran with
APPLIED = RESULTS / "applied.json"
PROJECT = "food-app-lnp"
JMETER = f"{PROJECT}-jmeter"
SERVICES = ["app", "lb", "observability", "postgres-exporter", "redis-sessions-exporter"]


# ---------- configuration ----------

def load_config(phase, overrides):
    file = LNP / "phases" / phase / "phase.toml"
    if not file.exists():
        sys.exit(f"There is no {file}")
    config = tomllib.loads(file.read_text(encoding="utf-8"))
    for override in overrides:
        path, separator, value = override.partition("=")
        *tables, key = path.split(".")
        table = config
        for name in tables:
            table = table.get(name, {})
        # Refuses unknown names, because a typo would silently test the old value
        if not separator or not tables or key not in table:
            sys.exit(f"--set {override}: expected table.name=value, with a name from {file}")
        try:
            table[key] = tomllib.loads(f"value = {value}")["value"]
        except tomllib.TOMLDecodeError:
            table[key] = value
    return config


# ---------- Docker ----------

def compose(config, *args, **options):
    command = ["docker", "compose", "-p", PROJECT, "-f", "compose.yaml", "-f", "lnp/compose.yaml", *args]
    # Overrides the .env of the dev stack, which docker compose also reads
    env = os.environ | {name: str(value).lower() if isinstance(value, bool) else str(value)
                        for name, value in config["stack"].items()}
    return subprocess.run(command, cwd=ROOT, env=env, check=True, **options)


def psql(config, sql, *args):
    return compose(config, "exec", "-T", "postgres", "psql", "-q", "-U", "user", "-d", "food_app", *args,
                   input=sql, text=True, encoding="utf-8", stdout=subprocess.PIPE).stdout


def app_url(config, path):
    return f"http://127.0.0.1:{config['stack']['SPRING_BOOT_PORT']}{path}"


def app_containers():
    """The names of the running app containers, of which there are APP_REPLICAS."""
    output = subprocess.run(["docker", "ps", "--format", "{{.Names}}",
                             "--filter", f"label=com.docker.compose.project={PROJECT}",
                             "--filter", "label=com.docker.compose.service=app"],
                            check=True, capture_output=True, text=True).stdout
    return sorted(output.split())


def replicas(config):
    # Runs from before there was a load balancer have no such setting
    return int(config["stack"].get("APP_REPLICAS", 1))


def is_ready(config):
    """Whether every app container is ready, and not just the one that the load balancer picks."""
    containers = app_containers()
    # They have no port on this machine, so the load balancer's container asks them
    return len(containers) == replicas(config) and all(
        subprocess.run(["docker", "exec", f"{PROJECT}-lb-1", "wget", "-q", "-T", "5", "-O", "/dev/null",
                        f"http://{container}:8080/actuator/health/readiness"], capture_output=True).returncode == 0
        for container in containers)


class CpuSampler:
    """Asks Docker every few seconds how much CPU each container uses."""

    def __enter__(self):
        self.samples = []
        self.stopped = threading.Event()
        self.thread = threading.Thread(target=self._sample)
        self.thread.start()
        return self

    def __exit__(self, *_):
        self.stopped.set()
        self.thread.join()

    def _sample(self):
        while not self.stopped.is_set():
            output = subprocess.run(["docker", "stats", "--no-stream", "--format", "{{.Name}} {{.CPUPerc}}"],
                                    capture_output=True, text=True).stdout
            for line in output.splitlines():
                name, percent = line.split()
                if name.startswith(PROJECT) and percent != "--":
                    self.samples.append((time.time(), name, float(percent.rstrip("%")) / 100))

    def average(self, container, start, end):
        """CPUs used, so 0.5 is half of one."""
        # A sample describes the seconds before it, so the first ones are from before the load
        values = [cpus for at, name, cpus in self.samples if name == container and start + 3 <= at <= end]
        return sum(values) / len(values) if values else math.nan


# ---------- test data ----------

def seed(config):
    variables = [option for name, value in config["data"].items() for option in ("-v", f"{name}={value}")]
    print(psql(config, (LNP / "seed.sql").read_text(encoding="utf-8"), *variables))


def read_users(config, count):
    rows = psql(config, f"""
        SELECT u.email, m.group_id, r.id AS round_id,
               min(o.restaurant_id) AS first_restaurant_id, max(o.restaurant_id) AS last_restaurant_id
        FROM app_user u
        JOIN membership m ON m.user_id = u.id
        JOIN lunch_round r ON r.group_id = m.group_id AND r.status = 'OPEN' AND r.closes_at > now()
        JOIN round_option o ON o.round_id = r.id
        WHERE u.email LIKE '%@lnp.test'
        GROUP BY u.id, m.group_id, r.id ORDER BY u.id LIMIT {int(count)}
        """, "--csv")
    users = list(csv.DictReader(rows.splitlines()))
    if len(users) < count:
        sys.exit(f"The test needs {count} users with an open round, but there are {len(users)}. "
                 "Run seed, with enough data.users")
    return [user | {"password": config["data"]["password"]} for user in users]


def log_in(config, user):
    request = urllib.request.Request(
        app_url(config, "/api/auth/login"),
        data=json.dumps({"email": user["email"], "password": user["password"]}).encode(),
        headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(request, timeout=60) as response:
            cookies = dict(cookie.split(";")[0].split("=", 1) for cookie in response.headers.get_all("Set-Cookie"))
            return user | {"session": cookies["SESSION"], "csrf": response.headers["X-XSRF-TOKEN"]}
    except urllib.error.HTTPError as e:
        sys.exit(f"Could not log in {user['email']}: {e}. Run seed again if data.password has changed")


def write_requests(config, file):
    """Writes the requests of the capacity test: who sends which one, in random order."""
    count = config["capacity"]["users"]
    print(f"Logging in {count} users ...")
    with ThreadPoolExecutor(4) as pool:
        users = list(pool.map(lambda user: log_in(config, user), read_users(config, count)))
    mix = config["capacity"]["mix"]
    chosen = random.Random(1)
    rows = []
    for request in chosen.choices(list(mix), list(mix.values()), k=20_000):
        user = chosen.choice(users)
        rows.append({
            "request": request,
            "session": user["session"],
            "csrf": user["csrf"],
            "round_id": user["round_id"],
            "restaurant_id": chosen.randint(int(user["first_restaurant_id"]), int(user["last_restaurant_id"])),
        })
    write_csv(file, rows)


def write_csv(file, rows):
    with file.open("w", newline="", encoding="utf-8") as output:
        writer = csv.DictWriter(output, rows[0].keys(), lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)


# ---------- running and measuring ----------

def jmeter(config, plan, name, folder, properties, *args):
    """Runs a plan without its GUI. Returns the samples, and the CPU use meanwhile."""
    inside = f"/results/{folder.name}"
    properties = properties | {
        "timeout_ms": config["limits"]["timeout_ms"],
        # Otherwise it only exits a minute after an open load, when its idle threads end
        "jmeterengine.force.system.exit": "true",
    }
    with CpuSampler() as cpu:
        compose(config, "run", "--rm", "--no-deps", "-T", "--name", JMETER, "jmeter",
                "-n", "-t", f"/plans/{plan}.jmx", "-l", f"{inside}/{name}.jtl", "-j", f"{inside}/{name}.log",
                *(f"-J{key}={value}" for key, value in properties.items()), *args,
                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    with (folder / f"{name}.jtl").open(encoding="utf-8", newline="") as file:
        samples = list(csv.DictReader(file))
    if not samples:
        sys.exit(f"JMeter sent no requests, see {folder / name}.log")
    return samples, cpu


def open_load(config, name, folder, rps, seconds):
    # Waits at the end, so that even the slowest request gets its response or its timeout
    drain = config["limits"]["timeout_ms"] / 1000 + 1
    schedule = f"rate({rps}/sec) random_arrivals({seconds} sec) rate({rps}/sec) pause({drain:.0f} sec)"
    return jmeter(config, "capacity", name, folder,
                  {"schedule": schedule, "csv": f"/results/{folder.name}/requests.csv"})


def percentile(sorted_values, percent):
    return sorted_values[max(0, math.ceil(len(sorted_values) * percent / 100) - 1)]


def measure(samples, seconds):
    times = sorted(int(sample["elapsed"]) for sample in samples)
    start = min(int(sample["timeStamp"]) for sample in samples)
    failed = [sample for sample in samples if sample["success"] != "true"]
    errors = {}
    for sample in failed:
        # A timeout has the name of a Java exception instead of a status
        code = sample["responseCode"].rsplit(".", 1)[-1]
        errors[code] = errors.get(code, 0) + 1
    # Responses while the load was on. Those that came later show that the app fell behind.
    in_time = sum(sample["success"] == "true"
                  and int(sample["timeStamp"]) + int(sample["elapsed"]) <= start + seconds * 1000
                  for sample in samples)
    return {
        "requests": len(samples),
        "throughput": round(in_time / seconds, 1),
        "p50_ms": percentile(times, 50),
        "p95_ms": percentile(times, 95),
        "p99_ms": percentile(times, 99),
        "error_percent": round(100 * len(failed) / len(samples), 2),
        "errors": errors,
    }


def measure_cpu(cpu, samples, seconds, limits):
    start = min(int(sample["timeStamp"]) for sample in samples) / 1000
    percents = {}
    for service, limit in limits.items():
        containers = app_containers() if service == "app" else [f"{PROJECT}-{service}-1"]
        used = [cpu.average(container, start, start + seconds) for container in containers]
        each = [None if math.isnan(cpus) or not limit else round(100 * cpus / limit) for cpus in used]
        known = [percent for percent in each if percent is not None]
        percents[f"{service}_cpu_percent"] = round(sum(known) / len(known)) if known else None
        if len(each) > 1:
            # Very different numbers mean that the load is not spread evenly
            percents[f"{service}_cpu_each"] = "/".join("?" if percent is None else str(percent) for percent in each)
    used = cpu.average(JMETER, start, start + seconds)
    percents["jmeter_cpus"] = None if math.isnan(used) else round(used, 2)
    return percents


def warm_up(config, folder):
    """Logs the users in and sends requests that are not measured, with extra CPU for the app.

    Java compiles the code that runs often while it is running. With half a CPU that takes
    minutes, in which the app is several times slower than afterwards.
    """
    settings = config["warmup"]

    def set_app_cpus(cpus):
        subprocess.run(["docker", "update", "--cpus", str(cpus), *app_containers()],
                       check=True, stdout=subprocess.DEVNULL)

    set_app_cpus(settings["app_cpus"])
    try:
        write_requests(config, folder / "requests.csv")
        print(f"Warming up for {settings['seconds']} s, with {settings['app_cpus']} CPUs ...")
        open_load(config, "warmup", folder, settings["rps"], settings["seconds"])
    finally:
        set_app_cpus(config["stack"]["APP_CPUS"])


def run_journey(config, folder, limits):
    settings = config["journey"]
    write_csv(folder / "users.csv", read_users(config, settings["users"]))
    print(f"{settings['users']} users for {settings['seconds']} s ...")
    samples, cpu = jmeter(config, "journey", "journey", folder,
                          settings | {"csv": f"/results/{folder.name}/users.csv"},
                          "-e", "-o", f"/results/{folder.name}/report")
    rows = []
    for label in [*dict.fromkeys(sample["label"] for sample in samples), "all"]:
        rows.append({"request": label} | measure(
            [sample for sample in samples if label in ("all", sample["label"])], settings["seconds"]))
    usage = measure_cpu(cpu, samples, settings["seconds"], limits)
    print(as_table(rows))
    print(f"\nCPU: {usage}\nJMeter's report: {folder / 'report' / 'index.html'}")
    total = rows[-1]
    return {"rows": rows, "cpu": usage,
            "outcome": f"{total['throughput']} req/s, p99 {total['p99_ms']} ms, {total['error_percent']}% errors"}


def run_capacity(config, folder, limits):
    settings, bounds = config["capacity"], config["limits"]
    rows, best = [], None
    for rps in range(settings["start_rps"], settings["max_rps"] + 1, settings["step_rps"]):
        print(f"{rps} req/s for {settings['step_seconds']} s ...")
        samples, cpu = open_load(config, f"{rps}-rps", folder, rps, settings["step_seconds"])
        row = ({"target_rps": rps} | measure(samples, settings["step_seconds"])
               | measure_cpu(cpu, samples, settings["step_seconds"], limits))
        rows.append(row)
        print(as_table([row]))
        if row["p99_ms"] > bounds["p99_ms"] or row["error_percent"] > bounds["error_percent"]:
            break
        best = row
    else:
        print("\nNo limit was crossed. Raise capacity.max_rps to find the ceiling")
    outcome = "too slow already at the first step" if best is None else (
        f"{'at least ' if best is rows[-1] else ''}{best['target_rps']} req/s at p99 {best['p99_ms']} ms")
    print(f"\n{as_table(rows)}\n\nCeiling: {outcome}, with {replicas(config)} x {limits['app']:g} CPU for the app")
    return {"rows": rows, "outcome": outcome}


def as_table(rows):
    def text(value):
        if isinstance(value, dict):
            return " ".join(f"{count}x {code}" for code, count in value.items()) or "-"
        return "?" if value is None else str(value)

    lines = [list(rows[0]), *([text(value) for value in row.values()] for row in rows)]
    widths = [max(len(line[column]) for line in lines) for column in range(len(lines[0]))]
    lines.insert(1, ["-" * width for width in widths])
    return "\n".join("| " + " | ".join(cell.ljust(width) for cell, width in zip(line, widths)) + " |"
                     for line in lines)


# ---------- commands ----------

def choose_step(config, prefix):
    """Applies the settings of a step to the stack, and returns its name."""
    names = [name for name in config.get("steps", {}) if name == prefix or name.startswith(prefix + "-")]
    if len(names) != 1:
        sys.exit(f"--step {prefix}: expected one of {', '.join(config.get('steps', {})) or 'none in this phase'}")
    config["stack"] |= config["steps"][names[0]]
    return names[0]


def slow_down_database(config):
    """Makes every round trip to the database take longer, if the phase has a proxy for it."""
    if config["stack"].get("DB_HOST") != "db-proxy":
        return
    # Fails when there is nothing to remove, which is fine
    subprocess.run(["docker", "exec", f"{PROJECT}-db-proxy-1", "/toxiproxy-cli", "toxic", "remove",
                    "-n", "slow", "postgres"], capture_output=True)
    compose(config, "exec", "-T", "db-proxy", "/toxiproxy-cli", "toxic", "add", "-t", "latency", "-n", "slow",
            "-a", f"latency={config['stack']['DB_LATENCY_MS']}", "postgres", stdout=subprocess.DEVNULL)


def up(config, args):
    step = choose_step(config, args.step) if args.step else None
    # A failure half-way must not leave the old settings on record
    APPLIED.unlink(missing_ok=True)
    proxy = ["db-proxy"] if config["stack"].get("DB_HOST") == "db-proxy" else []
    compose(config, "build", "app", "jmeter", *proxy)
    compose(config, "up", "-d", *proxy, *SERVICES)
    print("Waiting for the app, which takes a minute or two with half a CPU ...")
    deadline = time.time() + 300
    while not is_ready(config):
        if time.time() > deadline:
            sys.exit("The app is not ready after 5 minutes, see: python lnp/lnp.py compose logs app")
        time.sleep(2)
    # Only now, because it would slow down the start as well
    slow_down_database(config)
    RESULTS.mkdir(exist_ok=True)
    APPLIED.write_text(json.dumps({"phase": args.phase, "step": step, "stack": config["stack"]}), encoding="utf-8")
    print(f"Ready. API: {app_url(config, '')}  Grafana: http://localhost:{config['stack']['GRAFANA_PORT']}")


def use_applied_stack(config, args):
    if any(override.startswith("stack.") for override in args.set):
        sys.exit("Only up can change [stack], because the containers have to be replaced")
    applied = json.loads(APPLIED.read_text(encoding="utf-8")) if APPLIED.exists() else {}
    if applied.get("phase") != args.phase:
        sys.exit(f"Start the app with the settings of this phase first: python lnp/lnp.py up --phase {args.phase}")
    config["stack"] = applied["stack"]
    return applied["step"]


def run(config, args):
    step = use_applied_stack(config, args)
    if not is_ready(config):
        sys.exit("The app is not running. Start it with: python lnp/lnp.py up")
    parts = [f"{datetime.now():%Y%m%d-%H%M%S}", args.phase, args.test, step, args.label]
    folder = RESULTS / "-".join(part for part in parts if part)
    folder.mkdir(parents=True)
    limits = {"app": float(config["stack"]["APP_CPUS"]), "lb": float(config["stack"].get("LB_CPUS", 1)),
              "postgres": float(config["stack"]["DB_CPUS"])}
    warm_up(config, folder)
    summary = (run_journey if args.test == "journey" else run_capacity)(config, folder, limits)
    summary |= {"config": config}
    (folder / "summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    (folder / "summary.md").write_text(as_table(summary["rows"]) + "\n", encoding="utf-8")
    print(f"Saved in {folder}")


def results(config, args):
    rows = []
    for file in sorted(RESULTS.glob("*/summary.json")):
        summary = json.loads(file.read_text(encoding="utf-8"))
        rows.append({"run": file.parent.name, "servers": replicas(summary["config"]), "app_cpus": summary["config"]["stack"]["APP_CPUS"], "outcome": summary["outcome"]})
    print(as_table(rows) if rows else "No runs yet")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    common = argparse.ArgumentParser(add_help=False)
    common.add_argument("--phase", default="phase-0", help="a folder in lnp/phases (default: %(default)s)")
    common.add_argument("--set", action="append", default=[], metavar="TABLE.NAME=VALUE",
                        help="replace a value of phase.toml, for this command only")
    commands = parser.add_subparsers(required=True, metavar="command")

    def add(name, function):
        command = commands.add_parser(name, parents=[common])
        command.set_defaults(function=function)
        return command

    command = add("up", up)
    command.add_argument("--step", help="a name from [steps], or just its number")
    add("seed", lambda config, args: seed(config))
    command = add("run", run)
    command.add_argument("test", choices=["journey", "capacity"])
    command.add_argument("--label", help="added to the name of the results, such as 2-cpus")
    add("results", results)
    command = add("compose", lambda config, args: compose(config, *args.args))
    command.add_argument("args", nargs=argparse.REMAINDER)
    command = add("down", lambda config, args: compose(
        config, "--profile", "*", "down", *(["--volumes"] if args.volumes else [])))
    command.add_argument("--volumes", action="store_true", help="also delete the test data")

    args = parser.parse_args()
    try:
        args.function(load_config(args.phase, args.set), args)
    except subprocess.CalledProcessError as e:
        sys.exit(f"This command failed with exit code {e.returncode}: {' '.join(e.cmd)}")
    except KeyboardInterrupt:
        subprocess.run(["docker", "rm", "-f", JMETER], capture_output=True)
        sys.exit("Stopped")


if __name__ == "__main__":
    main()
