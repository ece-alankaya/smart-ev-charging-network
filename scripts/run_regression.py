"""Run the combined regression on fresh test-only PostgreSQL databases."""
import argparse
import os
import pathlib
import secrets
import shutil
import subprocess
import sys
import tempfile
import time
import uuid
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[1]
MODULES = {
    "api-gateway": "auth_test_db",
    "station-service": "station_test_db",
    "reservation-service": "reservation_test_db",
    "charging-service": "charging_test_db",
    "billing-service": "billing_test_db",
}


def command(args, cwd=ROOT, env=None, capture=False, check=True):
    # The commands and arguments passed through cmd.exe are fixed, not secrets.
    if os.name == "nt" and str(args[0]).lower().endswith(".cmd"):
        args = ["cmd.exe", "/d", "/c"] + args
    return subprocess.run(args, cwd=cwd, env=env, check=check,
                          text=True, stdout=subprocess.PIPE if capture else None,
                          stderr=subprocess.PIPE if capture else None)


def openssl_path():
    result = shutil.which("openssl")
    if not result and os.name == "nt":
        candidate = pathlib.Path(os.environ.get("ProgramFiles", r"C:\Program Files")) / "Git/usr/bin/openssl.exe"
        if candidate.is_file():
            result = str(candidate)
    if not result:
        raise RuntimeError("OpenSSL is required (Git for Windows includes it).")
    return result


def totals(module):
    reports = list((ROOT / module / "target/surefire-reports").glob("TEST-*.xml"))
    if not reports:
        raise RuntimeError(f"No Surefire reports for {module}")
    result = [0, 0, 0, 0]
    for report in reports:
        suite = ET.parse(report).getroot()
        for i, key in enumerate(("tests", "failures", "errors", "skipped")):
            result[i] += int(suite.attrib.get(key, "0"))
    return result


def run(port, system_maven=False):
    # CI uses the runner's installed Maven; local runs keep the Maven Wrapper.
    maven_path = shutil.which("mvn") if system_maven else None
    if system_maven and not maven_path:
        raise RuntimeError("--system-maven requires mvn on PATH")
    name = "watway-regression-" + uuid.uuid4().hex[:10]
    password = secrets.token_hex(32)
    run_env = os.environ.copy()
    run_env["POSTGRES_PASSWORD"] = password
    created = False
    result = []
    try:
        with tempfile.TemporaryDirectory(prefix="watway-test-keys-") as directory:
            key_dir = pathlib.Path(directory).resolve()
            private, public = key_dir / "private.pem", key_dir / "public.pem"
            openssl = openssl_path()
            command([openssl, "genpkey", "-algorithm", "RSA", "-out", str(private),
                     "-pkeyopt", "rsa_keygen_bits:2048"], capture=True)
            command([openssl, "pkey", "-in", str(private), "-pubout", "-out", str(public)], capture=True)
            # A unique transient container. No host data mount or production volume.
            command(["docker", "run", "-d", "--rm", "--name", name, "-p", f"127.0.0.1:{port}:5432",
                     "-e", "POSTGRES_USER=watway_test", "-e", "POSTGRES_DB=postgres",
                     "-e", "POSTGRES_PASSWORD", "postgres:17-alpine"], env=run_env)
            created = True
            deadline = time.monotonic() + 60
            while True:
                ready = command(["docker", "exec", name, "pg_isready", "-h", "127.0.0.1",
                                 "-U", "watway_test", "-d", "postgres"], capture=True, check=False)
                if ready.returncode == 0:
                    break
                if time.monotonic() >= deadline:
                    raise RuntimeError("Regression PostgreSQL did not become ready")
                time.sleep(2)
            for db in MODULES.values():
                command(["docker", "exec", name, "psql", "-U", "watway_test", "-d", "postgres",
                         "-v", "ON_ERROR_STOP=1", "-c", f"CREATE DATABASE {db};"])

            command(["java", "-version"])
            env = os.environ.copy()
            env.update({
                "DB_USERNAME": "watway_test", "DB_PASSWORD": password,
                "RUN_POSTGRES_TESTS": "true", "RABBITMQ_USERNAME": "test-only",
                "RABBITMQ_PASSWORD": "test-only", "RABBITMQ_HOST": "127.0.0.1",
                "RESERVATION_TO_STATION_KEY": "dev-station-key",
                "CHARGING_TO_RESERVATION_KEY": "test-only",
                "JWT_ISSUER": "comp301-gateway", "JWT_AUDIENCE": "comp301-api",
            })
            # Do not inherit a Spring datasource override that might bypass the test DBs.
            for key in list(env):
                if key.upper().startswith(("SPRING_DATASOURCE_", "SPRING_FLYWAY_",
                                           "SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_")) or key.upper() in (
                       "SPRING_APPLICATION_JSON", "SPRING_CONFIG_LOCATION",
                       "SPRING_CONFIG_ADDITIONAL_LOCATION", "SPRING_PROFILES_ACTIVE",
                       "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS", "MAVEN_OPTS", "MAVEN_ARGS"):
                    env.pop(key)
            for module, db in MODULES.items():
                print(f"=== {module} ===", flush=True)
                module_env = env.copy()
                module_env["DB_URL"] = f"jdbc:postgresql://127.0.0.1:{port}/{db}"
                is_can = module in ("api-gateway", "station-service")
                module_env["JWT_PUBLIC_KEY_FILE"] = public.as_uri() if is_can else str(public)
                module_env["JWT_PRIVATE_KEY_FILE"] = private.as_uri()
                maven = maven_path or ("mvnw.cmd" if os.name == "nt" else "./mvnw")
                build = command([maven, "-B", "-ntp", "clean", "verify"],
                                cwd=ROOT / module, env=module_env, check=False)
                try:
                    tests, failures, errors, skipped = totals(module)
                except RuntimeError:
                    tests, failures, errors, skipped = 0, 0, 0, 0
                success = build.returncode == 0 and tests > 0 and failures == errors == skipped == 0
                result.append((module, success, f"tests={tests} failures={failures} errors={errors} skipped={skipped}"))
    finally:
        if created:
            command(["docker", "stop", name], check=False)

    npm = "npm.cmd" if os.name == "nt" else "npm"
    front = ROOT / "frontend"
    front_env = dict(os.environ, VITE_API_MODE="real", VITE_ENABLE_API_MOCKS="false",
                     VITE_API_BASE_URL="http://localhost:8080")
    install = command([npm, "ci"], cwd=front, env=front_env, check=False)
    result.append(("frontend npm ci", install.returncode == 0, ""))
    if install.returncode == 0:
        for title, args in (
            ("Node transport", ["node", "--test", "tests/transport.node.js"]),
            ("Vitest", [npm, "test"]),
            ("Vite build", [npm, "run", "build"]),
            ("npm audit", [npm, "audit"]),
        ):
            print(f"=== {title} ===", flush=True)
            completed = command(args, cwd=front, env=front_env, check=False)
            result.append((title, completed.returncode == 0, ""))
    print("\n=== REGRESSION SUMMARY ===")
    for title, success, detail in result:
        print(f"{'PASS' if success else 'FAIL'}: {title} {detail}")
    if not all(success for _, success, _ in result):
        return 1
    print("PASS: ALL MODULES AND FRONTEND")
    return 0


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--db-port", type=int, default=55432)
    parser.add_argument("--system-maven", action="store_true",
                        help="Use installed mvn instead of downloading the Maven Wrapper distribution")
    options = parser.parse_args()
    if not 1024 <= options.db_port <= 65535 or options.db_port in (5432, 8080, 8081, 8082, 8083, 8084):
        parser.error("Choose a separate unused high port for the temporary regression DB.")
    sys.exit(run(options.db_port, options.system_maven))
