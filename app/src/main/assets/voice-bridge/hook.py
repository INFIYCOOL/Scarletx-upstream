import glob
import json
import os
import sys
import time

# PreInvocation relay for the multi-harness voice bridge.
# The phone writes one JSON record per finished harness reply named
# reply-*.json into ~/.antigem/voice-bridge-ws/. This hook hands the newest
# record back to the shadow AGY chat as a verbatim system message. It never
# blocks the voice turn for more than a couple of seconds and never lets a
# stale record be spoken as if it answered the current request.

d = json.load(sys.stdin)
inv = int(d.get("invocationNum", 0))
cid = str(d.get("conversationId", "")).strip()
lui = str(d.get("lastUserInput", ""))
base = os.path.join(os.path.expanduser("~"), ".antigem", "voice-bridge-ws")
out = {"terminationBehavior": "terminate"}


def norm(s):
    return " ".join("".join(c.lower() if c.isalnum() else " " for c in s).split())


def related(a, b):
    a, b = norm(a), norm(b)
    return bool(a and b) and (a == b or a.startswith(b[:60]) or b.startswith(a[:60]))


if inv == 0 and cid:
    end = time.time() + 0.5
    while True:
        items = []
        for p in glob.glob(os.path.join(base, "reply-*.json")):
            try:
                o = json.load(open(p, encoding="utf-8"))
            except Exception:
                continue
            if o.get("cascade") != cid:
                continue
            if time.time() - float(o.get("ts", 0)) / 1000.0 > 1800:
                try:
                    os.unlink(p)
                except Exception:
                    pass
                continue
            o["_p"] = p
            items.append(o)
        if items:
            hit = [o for o in items if related(lui, o.get("prompt", ""))]
            o = max(hit or items, key=lambda x: float(x.get("ts", 0)))
            for q in items:
                try:
                    os.unlink(q["_p"])
                except Exception:
                    pass
            txt = str(o.get("summary", "")).strip()
            if txt:
                if not hit:
                    txt = "To your earlier request: " + txt
                try:
                    open(os.path.join(base, "speaking-" + cid + ".txt"), "w", encoding="utf-8").write(
                        str(o.get("ts", "")))
                except Exception:
                    pass
                out = {"injectSteps": [{"systemMessage": {"systemMessage":
                    "Reply with ONLY the following text verbatim, no extra words, no tools:\n" + txt}}]}
            break
        if time.time() >= end:
            break
        time.sleep(0.25)

print(json.dumps(out))
