#!/usr/bin/env python3
"""Runs the 12 tickets against one build of the agent and appends one CSV row per ticket.

usage: run.py LABEL RUN [KEY=VALUE ...]     (jar: bench/jars/LABEL.jar, or --jar NAME)
Needs ANTHROPIC_API_KEY in the environment. Nothing secret is written to disk.
"""
import csv, json, os, secrets, shutil, subprocess, sys, tempfile, time, urllib.request, urllib.error

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
JAVA = os.path.join(os.environ["JAVA_HOME"], "bin", "java")
AGENT = "http://localhost:8080"


def http(method, path, body=None, ctype="text/plain"):
    req = urllib.request.Request(AGENT + path, data=body.encode() if body is not None else None, method=method)
    if body is not None:
        req.add_header("Content-Type", ctype)
    try:
        with urllib.request.urlopen(req, timeout=180) as r:
            return r.status, json.loads(r.read() or b"{}")
    except urllib.error.HTTPError as e:
        return e.code, {"status": "HTTP_%d" % e.code, "message": e.read().decode(errors="replace")[:300]}
    except (urllib.error.URLError, TimeoutError) as e:  # a cut call is its own class, and the run keeps its rows
        return 0, {"status": "TIMED_OUT", "message": str(e)[:300]}


def start(jar, log, env):
    f = open(log, "w")
    p = subprocess.Popen([JAVA, "-jar", jar], stdout=f, stderr=subprocess.STDOUT, env=env)
    for _ in range(400):
        if p.poll() is not None:
            sys.exit("did not start: " + log)
        if "Started" in open(log, errors="replace").read():
            return p
        time.sleep(0.3)
    sys.exit("timeout starting: " + log)


def main():
    label, run = sys.argv[1], sys.argv[2]
    extra = dict(a.split("=", 1) for a in sys.argv[3:])
    jar = extra.pop("--jar", label)
    server_jar = extra.pop("--server", "booking-mcp-server")
    tickets = extra.pop("--tickets", "tickets")
    env = dict(os.environ, BOOKING_MCP_TOKEN=secrets.token_hex(16), BOOKING_MCP_STATE_SECRET=secrets.token_hex(32), **extra)
    shutil.rmtree(os.path.join(tempfile.gettempdir(), "support-agent-checkpoints"), ignore_errors=True)
    logs = os.path.join(ROOT, "bench", "logs")
    os.makedirs(logs, exist_ok=True)
    server = start(os.path.join(ROOT, "bench", "jars", server_jar + ".jar"), os.path.join(logs, "server.log"), env)
    agent = start(os.path.join(ROOT, "bench", "jars", jar + ".jar"), os.path.join(logs, "%s-%s.log" % (label, run)), env)
    rows, transcript = [], []
    try:
        for t in json.load(open(os.path.join(ROOT, "bench", tickets + ".json"))):
            session = "%s-%s-%s" % (t["id"], label, run)
            before, ok, run_id, t0 = http("GET", "/bench/usage")[1], True, None, time.time()
            for step in t["steps"]:
                if "say" in step:
                    code, reply = http("POST", "/support/" + session, step["say"])
                    transcript.append("> " + step["say"])
                else:
                    code, reply = http("POST", "/support/%s/%s/approval" % (session, run_id),
                                       json.dumps({"approved": step["approve"], "by": "Ana"}), "application/json")
                    transcript.append("> [supervisor Ana: %s]" % ("approve" if step["approve"] else "decline"))
                run_id = reply.get("run") or run_id
                msg = reply.get("message") or ""
                good = (reply.get("status") == step["status"]
                        and all(h.lower() in msg.lower() for h in step.get("has", []))
                        and not any(n.lower() in msg.lower() for n in step.get("not", [])))
                ok = ok and good
                transcript.append("  [%s %s %s] %s" % (code, reply.get("status"), "ok" if good else "WRONG", msg))
            after = http("GET", "/bench/usage")[1]
            d = {k: after[k] - before[k] for k in after}
            rows.append([label, run, t["id"], int(ok), d["modelCalls"], d["toolCalls"], d["inputTokens"], d["outputTokens"],
                         round(time.time() - t0, 2)])
            transcript.append("  %s: %s  model calls %d, lookups %d, tokens in %d out %d\n" % (
                t["id"], "PASS" if ok else "FAIL", d["modelCalls"], d["toolCalls"], d["inputTokens"], d["outputTokens"]))
    finally:
        try:
            reasons = http("GET", "/bench/finish-reasons")[1]
            if "status" not in reasons:
                transcript.append("finish reasons: %s" % json.dumps(reasons, sort_keys=True))
        except Exception:
            pass
        agent.terminate(); server.terminate(); agent.wait(); server.wait()
    out = os.path.join(ROOT, "bench", "results.csv" if tickets == "tickets" else "results-%s.csv" % tickets)
    new = not os.path.exists(out)
    with open(out, "a", newline="") as f:
        w = csv.writer(f)
        if new:
            w.writerow(["label", "run", "ticket", "ok", "model_calls", "lookups", "input_tokens", "output_tokens", "seconds"])
        w.writerows(rows)
    open(os.path.join(logs, "%s-%s.transcript.txt" % (label, run)), "w").write("\n".join(transcript) + "\n")
    print("%s run %s: %d/%d ok, in %d out %d" % (label, run, sum(r[3] for r in rows), len(rows),
                                                  sum(r[6] for r in rows), sum(r[7] for r in rows)))


main()
