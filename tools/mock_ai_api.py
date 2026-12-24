"""Local stand-in for the Claude API and the Gemini API, used only to exercise the app end to end
without a key.

It answers the calls the app makes with canned content and writes every request it receives to
requests.jsonl so the wire format can be checked:

  Claude: GET /v1/models/{id}, POST /v1/messages (plain and streamed)
  Gemini: POST /v1beta/models/{id}:generateContent and :streamGenerateContent?alt=sse

Words in the newest user message change the answer: "simulate overload", "simulate quota" (Gemini),
"simulate blocked" (Gemini), "not food", and in chat "think slowly" and "write slowly".
Workout plans take their dumbbell weights from the context the app sends, the way the real trainer is
told to: a weight the user owns or has logged, one step up after a session where every rep was done,
and no number at all when nothing says which weights they have.
Food follows the context too: when it says the user is vegan or vegetarian, the meal is read as tofu
rather than chicken and every food suggested fits.
The key changes it too: a Claude key starting sk-ant-bad or a Gemini key starting bad is rejected,
and a Gemini key containing noformat, noschema or nothink makes the server refuse the newest
schema field, every schema field, or thinking levels, as an older API version would.
"""
import json, re, sys, time, os
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

LOG = os.path.join(os.path.dirname(os.path.abspath(__file__)), "requests.jsonl")  # next to this script
NUTRIENT_KEYS = None


def nutrients(schema, **values):
    keys = list(schema["properties"]["items"]["items"]["properties"]["nutrients"]["properties"].keys())
    return {k: float(values.get(k, 0)) for k in keys}


def canned(schema, last, system=""):
    """The reply for a structured request, chosen by what the schema asks for."""
    props = schema["properties"]
    if "is_food" in props:
        return meal(schema, last, system)
    if "blocks" in props:
        return workout(schema, last, system)
    if "exercise" in props:
        return swap(schema, last, system)
    return debrief(schema, last)


def schema_from_outline(text):
    """Rebuilds just enough of a schema from the JSON outline the app puts in a prompt."""
    start, end = text.find("{", text.find("exactly this shape")), text.rfind("}")
    outline = json.loads(text[start:end + 1])

    def to_schema(node):
        if isinstance(node, dict):
            return {"type": "object", "properties": {k: to_schema(v) for k, v in node.items()}}
        if isinstance(node, list):
            return {"type": "array", "items": to_schema(node[0])}
        return {"type": "number" if isinstance(node, (int, float)) and not isinstance(node, bool) else "string"}

    return to_schema(outline)


def eats(system):
    """The way of eating in the app's context: "vegan", "everything", "unstated" and so on, or "" with no context."""
    found = re.search(r"^(?:Way of eating|Eats): ([^.(,\n]*)", system, re.M)
    if not found:
        return ""
    words = found.group(1).lower()
    return "unstated" if words.startswith("not") else "everything" if "everything" in words else words.split()[0]


def meal(schema, body_text, system=""):
    if "not food" in body_text.lower():
        return {"is_food": False, "meal_name": "", "summary": "I can't see anything edible here.", "items": [],
                "confidence": "low", "assumptions": "", "coach_note": ""}
    if eats(system) in ("vegan", "vegetarian"):
        # The same bowl as below, read the way the app tells the model to read it for someone who eats no meat.
        bowl = meal(schema, body_text)
        bowl["meal_name"] = "Tofu, rice and broccoli bowl"
        bowl["summary"] = "Grilled firm tofu over white rice with steamed broccoli and a drizzle of olive oil."
        bowl["items"][0] = {
            "name": "Grilled firm tofu", "portion": "about 150 g", "grams": 150,
            "nutrients": nutrients(schema, calories=216, protein_g=26, carbs_g=4.2, fat_g=13, saturated_fat_g=1.9,
                                   fiber_g=3.5, sodium_mg=21, potassium_mg=355, calcium_mg=1020, iron_mg=4,
                                   magnesium_mg=87, zinc_mg=2.4, folate_mcg=44, vitamin_b6_mg=0.1)}
        bowl["assumptions"] = "I took the grilled pieces to be firm tofu, since that fits how you eat, and assumed about a teaspoon of oil in total."
        bowl["coach_note"] = "A solid protein hit for your goal, and the tofu covers calcium too. Add fruit or a handful of nuts later for vitamin C and healthy fats."
        return bowl
    return {
        "is_food": True,
        "meal_name": "Chicken, rice and broccoli bowl",
        "summary": "Grilled chicken breast over white rice with steamed broccoli and a drizzle of olive oil.",
        "items": [
            {"name": "Grilled chicken breast", "portion": "1 medium breast (about 150 g)", "grams": 150,
             "nutrients": nutrients(schema, calories=248, protein_g=46.5, carbs_g=0, fat_g=5.4, saturated_fat_g=1.5,
                                    cholesterol_mg=128, sodium_mg=111, potassium_mg=384, calcium_mg=23, iron_mg=1.6,
                                    magnesium_mg=44, zinc_mg=1.5, vitamin_a_mcg=9, vitamin_b6_mg=0.9, vitamin_b12_mcg=0.5,
                                    folate_mcg=6, vitamin_e_mg=0.4, vitamin_k_mcg=0.5, vitamin_d_mcg=0.2)},
            {"name": "Steamed white rice", "portion": "1 cup (about 160 g)", "grams": 160,
             "nutrients": nutrients(schema, calories=206, protein_g=4.3, carbs_g=44.5, fat_g=0.4, fiber_g=0.6,
                                    sugar_g=0.1, sodium_mg=2, potassium_mg=55, calcium_mg=16, iron_mg=1.9,
                                    magnesium_mg=19, zinc_mg=0.8, folate_mcg=92, vitamin_b6_mg=0.1)},
            {"name": "Steamed broccoli", "portion": "1 cup florets (about 90 g)", "grams": 90,
             "nutrients": nutrients(schema, calories=31, protein_g=2.5, carbs_g=6, fat_g=0.3, fiber_g=2.4, sugar_g=1.5,
                                    sodium_mg=30, potassium_mg=288, calcium_mg=43, iron_mg=0.7, magnesium_mg=19,
                                    zinc_mg=0.4, vitamin_a_mcg=28, vitamin_c_mg=80, vitamin_e_mg=0.7, vitamin_k_mcg=92,
                                    vitamin_b6_mg=0.2, folate_mcg=57)},
            {"name": "Olive oil", "portion": "1 tsp (about 5 g)", "grams": 5,
             "nutrients": nutrients(schema, calories=40, fat_g=4.5, saturated_fat_g=0.6, vitamin_e_mg=0.7, vitamin_k_mcg=3)},
        ],
        "confidence": "medium",
        "assumptions": "I assumed the chicken was grilled without skin and about a teaspoon of oil was used in total.",
        "coach_note": "A strong protein hit for your goal. Add fruit or yoghurt later to cover calcium and vitamin C.",
    }


def ex(name, equipment="none", sets=1, reps=0, dur=0, per_side=False, load="bodyweight", rest=0, how="", cues=(), easier="", harder="",
       weight=0, unit="kg"):
    return {"name": name, "equipment": equipment, "sets": sets, "reps": reps, "duration_seconds": dur,
            "per_side": per_side, "load": load, "weight": weight, "weight_unit": unit, "rest_seconds": rest,
            "instructions": how or f"Set up for the {name.lower()} and move with control through the full range.",
            "form_cues": list(cues) or ["Brace your core", "Move slowly on the way down"],
            "easier": easier or "Reduce the range of motion.", "harder": harder or "Add a two-second pause at the hardest point."}


def section(system, tag):
    found = re.search(r"<%s>(.*?)</%s>" % (tag, tag), system, re.S)
    return found.group(1) if found else ""


def dumbbell(system, lift):
    """Chooses a dumbbell weight for one lift the way the app's trainer is told to: from what the
    user owns or has logged, one step up after a session where every rep was hit, and no number at
    all when nothing says which weights they have. Returns (weight, unit, load in words, note)."""
    unit = "lb" if "imperial units" in system else "kg"
    number = r"(\d+(?:\.\d+)?) %s" % unit
    owned_line = re.search(r"- Dumbbells: has ([^\n(]*)", section(system, "equipment"))
    owned = sorted(float(n) for n in re.findall(number, owned_line.group(1))) if owned_line else []
    line = re.search(r"- %s: ([^\n]*)" % re.escape(lift), section(system, "lift_progress"), re.I)
    if line:
        # The newest session is the last one on the line, e.g. "2026-12-08 10 kg × 12, 12, 10 (effort 6/10)".
        latest = line.group(1).split(" | ")[-1]
        last = float(re.search(number, latest).group(1))
        reps = [int(n) for n in re.findall(r"\d+", latest.split("×", 1)[1].split("(")[0])] if "×" in latest else []
        heavier = [w for w in owned if w > last]
        if reps and min(reps) >= 10 and "too hard" not in latest:
            step = heavier[0] if heavier else (last + (5 if unit == "lb" else 2) if not owned else last)
            if step > last:
                return step, unit, "%g %s dumbbell" % (step, unit), "%s goes from %g to %g %s today." % (lift, last, step, unit)
        return last, unit, "%g %s dumbbell" % (last, unit), "%s stays at %g %s until every set is complete." % (lift, last, unit)
    if owned:
        start = owned[len(owned) // 2] if len(owned) > 2 else owned[0]
        return start, unit, "%g %s dumbbell" % (start, unit), ""
    return 0, unit, "a dumbbell you could lift about 12 times", ""


def workout(schema, body_text, system=""):
    yoga = "type: yoga" in body_text.lower()
    if yoga:
        return {"title": "Evening unwind flow", "type": "yoga", "focus": "Hips, hamstrings and spine", "estimated_minutes": 20,
                "intensity": "easy", "coach_intro": "A slow flow to open the hips after a day of sitting.",
                "blocks": [{"name": "Flow", "kind": "flow", "rounds": 1, "exercises": [
                    ex("Cat-cow", "Yoga mat", dur=6), ex("Low lunge", "Yoga mat", dur=5, per_side=True), ex("Child's pose", "Yoga mat", dur=6)]}],
                "progression_note": "Next time hold each pose for five more breaths."}
    squat, unit, squat_load, squat_note = dumbbell(system, "Goblet squat")
    row, _, row_load, row_note = dumbbell(system, "Dumbbell row")
    notes = " ".join(n for n in (squat_note, row_note) if n)
    return {
        "title": "Full-body dumbbell basics", "type": "strength", "focus": "Legs, push, pull and core", "estimated_minutes": 30,
        "intensity": "moderate",
        "coach_intro": notes or ("First session, so today is about learning the main patterns with a load you can control. "
                                 "Leave two reps in the tank on every set. We build from here."),
        "blocks": [
            {"name": "Warm-up", "kind": "warmup", "rounds": 1, "exercises": [
                ex("Jumping jacks", dur=6, how="Jump your feet wide as your arms go overhead, then return.", cues=["Stay light on your feet", "Breathe steadily"]),
                ex("World's greatest stretch", "Yoga mat", dur=5, per_side=True, cues=["Long back leg", "Rotate from the upper back"]),
            ]},
            {"name": "Strength", "kind": "main", "rounds": 1, "exercises": [
                ex("Goblet squat", "Dumbbells", sets=2, reps=10, load=squat_load, weight=squat, unit=unit, rest=6,
                   how="Hold one dumbbell at your chest. Sit down between your hips, then drive up through your whole foot.",
                   cues=["Chest tall", "Knees track over toes", "Full foot on the floor"], easier="Squat to a chair.", harder="Three-second lowering."),
                ex("Dumbbell row", "Dumbbells", sets=1, reps=12, per_side=True, load=row_load, weight=row, unit=unit, rest=0),
            ]},
            {"name": "Core circuit", "kind": "main", "rounds": 2, "exercises": [
                ex("Dead bug", "Yoga mat", reps=8, per_side=True, rest=0),
                ex("Forearm plank", "Yoga mat", dur=6, rest=5),
            ]},
        ],
        "progression_note": "If every set felt like two reps were left, add a rep per set next time before adding load.",
    }


def swap(schema, body_text, system=""):
    weight, unit, load, _ = dumbbell(system, "Dumbbell split squat")
    return {"exercise": ex("Dumbbell split squat", "Dumbbells", sets=2, reps=8, per_side=True, load=load, weight=weight, unit=unit, rest=6,
                           cues=["Long stride", "Front shin near vertical"]),
            "why": "It trains the same muscles with less load on the lower back."}


def debrief(schema, body_text):
    return {"debrief": "Solid first session. You hit every set and logged an extra rep on the squats, which tells me the load "
                       "is a touch light. Your effort rating fits a session we can build on. Next time we add a set.",
            "next_session_hint": "Progress goblet squat to 3 sets and add a hinge pattern."}


CHAT = ("You're on track today. **Protein** is the gap: you're about 45 g short.\n\n"
        "- %s\n- %s\n\nEither closes most of it.")
PLANTS = ("Soy yoghurt with berries and hemp seeds", "Hummus and chickpeas on toast")
NO_MEAT = ("Greek yoghurt with berries", "Two eggs on toast")
FOODS = {"vegan": PLANTS, "unstated": PLANTS, "vegetarian": NO_MEAT, "halal": NO_MEAT, "kosher": NO_MEAT}


def chat(system):
    """The chat reply, with food that fits the way of eating in the context."""
    return CHAT % FOODS.get(eats(system), ("Greek yoghurt with berries", "A tin of tuna on toast"))


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *args):
        pass

    def _json(self, code, obj):
        data = json.dumps(obj).encode()
        self.send_response(code)
        self.send_header("content-type", "application/json")
        self.send_header("content-length", str(len(data)))
        self.send_header("request-id", "req_mock")
        self.end_headers()
        self.wfile.write(data)

    def _error(self, code, kind, message):
        self._json(code, {"type": "error", "error": {"type": kind, "message": message}, "request_id": "req_mock"})

    def _record(self, body):
        slim = json.loads(json.dumps(body)) if body is not None else None
        if slim:
            for c in slim.get("contents", []):
                for part in c.get("parts", []):
                    if "inlineData" in part:
                        part["inlineData"]["data"] = f"<{len(part['inlineData']['data'])} base64 chars>"
            for m in slim.get("messages", []):
                if isinstance(m.get("content"), list):
                    for b in m["content"]:
                        if b.get("type") == "image":
                            b["source"]["data"] = f"<{len(b['source']['data'])} base64 chars>"
            if isinstance(slim.get("system"), str) and len(slim["system"]) > 6000:
                slim["system"] = slim["system"][:6000] + "…"
        secret = ("x-api-key", "authorization", "x-goog-api-key")
        headers = {k.lower(): ("<redacted>" if k.lower() in secret else v) for k, v in self.headers.items()}
        with open(LOG, "a") as f:
            f.write(json.dumps({"method": self.command, "path": self.path, "headers": headers, "body": slim}) + "\n")

    def _auth_ok(self):
        # The API takes a key in either header; current SDKs send Authorization: Bearer.
        key = self.headers.get("x-api-key", "") or self.headers.get("authorization", "").removeprefix("Bearer ")
        if key.startswith("sk-ant-bad"):
            self._error(401, "authentication_error", "invalid x-api-key")
            return False
        if not key or not self.headers.get("anthropic-version"):
            self._error(401, "authentication_error", "missing credential or anthropic-version")
            return False
        return True

    def do_GET(self):
        self._record(None)
        if not self._auth_ok():
            return
        if self.path.startswith("/v1/models/"):
            mid = self.path.split("/v1/models/")[1].split("?")[0]
            names = {"claude-opus-5-6": "Claude Opus 5.6", "claude-sonnet-5-6": "Claude Sonnet 5.6", "claude-haiku-5-5": "Claude Haiku 5.5"}
            if mid not in names:
                return self._error(404, "not_found_error", f"model: {mid}")
            return self._json(200, {"type": "model", "id": mid, "display_name": names[mid], "created_at": "2026-10-01T00:00:00Z"})
        self._error(404, "not_found_error", "no such route")

    def do_POST(self):
        length = int(self.headers.get("content-length", 0))
        body = json.loads(self.rfile.read(length) or b"{}")
        self._record(body)
        if self.path.startswith("/v1beta/models/"):
            return self._gemini(body)
        if not self._auth_ok():
            return
        if not self.path.startswith("/v1/messages"):
            return self._error(404, "not_found_error", "no such route")

        # The same request-shape rules the real API applies to these models.
        problems = []
        thinking = body.get("thinking")
        if thinking and thinking.get("type") != "adaptive":
            problems.append("thinking: only adaptive is accepted")
        for key in ("temperature", "top_p", "top_k"):
            if key in body:
                problems.append(f"{key}: not supported")
        if "fallbacks" in body and "server-side-fallback-2026-07-01" not in self.headers.get("anthropic-beta", ""):
            problems.append("fallbacks: requires the server-side-fallback-2026-07-01 beta")
        if "fallbacks" in body and body.get("model") == "claude-haiku-5-5":
            problems.append("fallbacks: not available on this model")
        fmt = (body.get("output_config") or {}).get("format")
        if fmt is not None and (fmt.get("type") != "json_schema" or "schema" not in fmt):
            problems.append("output_config.format: expected {type: json_schema, schema}")
        if not body.get("max_tokens") or not body.get("messages") or body["messages"][0]["role"] != "user":
            problems.append("max_tokens and messages (starting with a user turn) are required")
        if problems:
            return self._error(400, "invalid_request_error", "; ".join(problems))

        texts = []
        for m in body["messages"]:
            c = m["content"]
            texts.append(c if isinstance(c, str) else " ".join(b.get("text", "") for b in c))
        last = texts[-1]
        if "simulate overload" in last.lower():
            return self._error(529, "overloaded_error", "Overloaded")

        if body.get("stream"):
            return self._stream(body, last)

        if fmt:
            system = body.get("system") or ""
            if not isinstance(system, str):
                system = " ".join(block.get("text", "") for block in system)
            text = json.dumps(canned(fmt["schema"], last, system))
        else:
            text = "Protein is at 54% with dinner still to come, so you're in good shape. Get the session in before you eat and it's a strong day."
        time.sleep(1.2)
        self._json(200, {
            "id": "msg_mock", "type": "message", "role": "assistant", "model": body["model"],
            "content": [{"type": "thinking", "thinking": "", "signature": "mock"}, {"type": "text", "text": text}],
            "stop_reason": "end_turn", "stop_sequence": None,
            "usage": {"input_tokens": 1200, "output_tokens": 400},
        })

    def _stream(self, body, last=""):
        self.send_response(200)
        self.send_header("content-type", "text/event-stream")
        self.send_header("cache-control", "no-cache")
        self.send_header("connection", "close")
        self.end_headers()

        def event(name, data):
            self.wfile.write(f"event: {name}\ndata: {json.dumps(data)}\n\n".encode())
            self.wfile.flush()

        event("message_start", {"type": "message_start", "message": {
            "id": "msg_mock", "type": "message", "role": "assistant", "model": body["model"], "content": [],
            "stop_reason": None, "stop_sequence": None, "usage": {"input_tokens": 900, "output_tokens": 1}}})
        event("content_block_start", {"type": "content_block_start", "index": 0, "content_block": {"type": "thinking", "thinking": "", "signature": ""}})
        event("content_block_delta", {"type": "content_block_delta", "index": 0, "delta": {"type": "signature_delta", "signature": "mock"}})
        event("content_block_stop", {"type": "content_block_stop", "index": 0})
        # "think slowly" holds the stream open with nothing arriving, to test stopping a reply early.
        time.sleep(30 if "think slowly" in last.lower() else 0.8)
        event("content_block_start", {"type": "content_block_start", "index": 1, "content_block": {"type": "text", "text": ""}})
        system = body.get("system") or ""
        if not isinstance(system, str):
            system = " ".join(block.get("text", "") for block in system)
        words = chat(system).split(" ")
        for i, w in enumerate(words):
            event("content_block_delta", {"type": "content_block_delta", "index": 1,
                                          "delta": {"type": "text_delta", "text": w + (" " if i < len(words) - 1 else "")}})
            time.sleep(0.7 if "write slowly" in last.lower() else 0.05)
        event("content_block_stop", {"type": "content_block_stop", "index": 1})
        event("message_delta", {"type": "message_delta", "delta": {"stop_reason": "end_turn", "stop_sequence": None},
                                "usage": {"output_tokens": 60}})
        event("message_stop", {"type": "message_stop"})
        self.close_connection = True

    # --- Gemini ---------------------------------------------------------------------------------

    THINKING = {"gemini-3.8-flash": {"LOW", "MEDIUM", "HIGH"},
                "gemini-3.5-flash-lite": {"MINIMAL", "LOW", "MEDIUM", "HIGH"},
                "gemini-helium": {"MINIMAL", "LOW", "MEDIUM", "HIGH", "XHIGH"}}

    def _g_error(self, code, status, message):
        self._json(code, {"error": {"code": code, "message": message, "status": status}})

    def _gemini(self, body):
        match = re.match(r"^/v1beta/models/([^:/?]+):(generateContent|streamGenerateContent)(\?.*)?$", self.path)
        if not match:
            return self._g_error(404, "NOT_FOUND", "no such route")
        model, method, query = match.group(1), match.group(2), match.group(3) or ""
        key = self.headers.get("x-goog-api-key", "")
        if not key:
            return self._g_error(403, "PERMISSION_DENIED", "Method doesn't allow unregistered callers. Please use API Key.")
        if key.startswith("bad"):
            return self._g_error(400, "INVALID_ARGUMENT", "API key not valid. Please pass a valid API key.")
        if not model.startswith("gemini-") or model == "gemini-nope":
            return self._g_error(404, "NOT_FOUND", f"models/{model} is not found for API version v1beta, or is not supported for generateContent.")

        # Unknown fields are refused the way Google's JSON parser refuses them.
        def unknown(name, where):
            return self._g_error(400, "INVALID_ARGUMENT", f"Invalid JSON payload received. Unknown name \"{name}\" at '{where}': Cannot find field.")

        for name in body:
            if name not in ("contents", "systemInstruction", "generationConfig", "safetySettings", "tools", "toolConfig", "cachedContent"):
                return unknown(name, "")
        config = body.get("generationConfig") or {}
        allowed = {"responseFormat", "responseMimeType", "responseJsonSchema", "thinkingConfig", "maxOutputTokens",
                   "temperature", "topP", "topK", "candidateCount", "stopSequences", "seed"}
        if "noformat" in key or "noschema" in key:
            allowed.discard("responseFormat")
        if "noschema" in key:
            allowed.discard("responseJsonSchema")
        for name in config:
            if name not in allowed:
                return unknown(name, "generation_config")
        level = (config.get("thinkingConfig") or {}).get("thinkingLevel")
        if level is not None and ("nothink" in key or level not in self.THINKING.get(model, {"LOW", "MEDIUM", "HIGH"})):
            return self._g_error(400, "INVALID_ARGUMENT", f"Thinking level {level} is not supported for this model.")

        contents = body.get("contents") or []
        problems = []
        if not contents or contents[0].get("role") != "user" or contents[-1].get("role") != "user":
            problems.append("contents must start and end with a user turn")
        if any(c.get("role") not in ("user", "model") or not c.get("parts") for c in contents):
            problems.append("each content needs role user or model and at least one part")
        if any(a.get("role") == b.get("role") for a, b in zip(contents, contents[1:])):
            problems.append("turns must alternate between user and model")
        for c in contents:
            parts = c.get("parts", [])
            images = [i for i, part in enumerate(parts) if "inlineData" in part]
            if images and (c is not contents[-1] or images[0] != 0 or parts[0]["inlineData"].get("mimeType") != "image/jpeg"):
                problems.append("expected one image/jpeg part, first in the newest turn")
        fmt = config.get("responseFormat")
        if fmt is not None and ((fmt.get("text") or {}).get("mimeType") != "APPLICATION_JSON" or "schema" not in fmt["text"]):
            problems.append("responseFormat: expected {text: {mimeType: APPLICATION_JSON, schema}}")
        if "responseJsonSchema" in config and config.get("responseMimeType") != "application/json":
            problems.append("responseJsonSchema needs responseMimeType application/json")
        if method == "streamGenerateContent" and "alt=sse" not in query:
            problems.append("this mock only serves streams as alt=sse")
        if problems:
            return self._g_error(400, "INVALID_ARGUMENT", "; ".join(problems))

        last = " ".join(part.get("text", "") for part in contents[-1]["parts"])
        system = " ".join(part.get("text", "") for part in (body.get("systemInstruction") or {}).get("parts", []))
        if "simulate overload" in last.lower():
            return self._g_error(503, "UNAVAILABLE", "The model is overloaded. Please try again later.")
        if "simulate quota" in last.lower():
            return self._g_error(429, "RESOURCE_EXHAUSTED", "You exceeded your current quota, please check your plan and billing details.")
        usage = {"promptTokenCount": 1200, "candidatesTokenCount": 400, "thoughtsTokenCount": 150, "totalTokenCount": 1750}
        if "simulate blocked" in last.lower():
            return self._json(200, {"promptFeedback": {"blockReason": "SAFETY"}, "usageMetadata": usage, "modelVersion": model})

        if method == "streamGenerateContent":
            return self._g_stream(model, last, system)

        schema = (fmt or {}).get("text", {}).get("schema") or config.get("responseJsonSchema")
        if schema:
            text = json.dumps(canned(schema, last, system))
        elif config.get("responseMimeType") == "application/json":
            # Asked for JSON with the shape only described in words: answer as a looser model would.
            text = "Here is the JSON you asked for:\n```json\n" + json.dumps(canned(schema_from_outline(system), last, system)) + "\n```"
        elif "single word OK" in last:
            text = "OK"
        else:
            text = "Protein is at 54% with dinner still to come, so you're in good shape. Get the session in before you eat and it's a strong day."
        time.sleep(1.2)
        self._json(200, {
            "candidates": [{"content": {"role": "model", "parts": [
                {"text": "Working out what the user needs.", "thought": True}, {"text": text}]},
                "finishReason": "STOP", "index": 0}],
            "usageMetadata": usage, "modelVersion": model, "responseId": "mock"})

    def _g_stream(self, model, last, system=""):
        self.send_response(200)
        self.send_header("content-type", "text/event-stream")
        self.send_header("cache-control", "no-cache")
        self.send_header("connection", "close")
        self.end_headers()

        def chunk(text, finish=None, thought=False):
            part = {"text": text}
            if thought:
                part["thought"] = True
            candidate = {"content": {"role": "model", "parts": [part]}, "index": 0}
            if finish:
                candidate["finishReason"] = finish
            data = {"candidates": [candidate], "modelVersion": model, "responseId": "mock"}
            if finish:
                data["usageMetadata"] = {"promptTokenCount": 900, "candidatesTokenCount": 60, "totalTokenCount": 960}
            self.wfile.write(f"data: {json.dumps(data)}\r\n\r\n".encode())
            self.wfile.flush()

        chunk("Thinking about the user's day.", thought=True)
        time.sleep(30 if "think slowly" in last.lower() else 0.8)
        words = chat(system).split(" ")
        for i, w in enumerate(words):
            final = i == len(words) - 1
            chunk(w + ("" if final else " "), finish="STOP" if final else None)
            time.sleep(0.7 if "write slowly" in last.lower() else 0.05)
        self.close_connection = True


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8787
    open(LOG, "w").close()
    ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()
