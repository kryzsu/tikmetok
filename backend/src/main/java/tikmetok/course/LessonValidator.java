package tikmetok.course;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Server-side checks of a lesson file. The browser (validate.js) gives the same
 * messages while typing; this makes sure nothing broken is stored anyway.
 */
public final class LessonValidator {

    private static final Set<String> STATES = Set.of("ok", "warn", "highlight", "down", "hidden");
    private static final Set<String> SERVER_FIELDS = Set.of("video", "captionsFile");

    private LessonValidator() {}

    /** Problems that prevent saving. A draft may still lack its scene or video. */
    public static List<String> forSaving(JsonNode l) {
        List<String> h = new ArrayList<>();
        if (l == null || !l.isObject()) return List.of("The file must be one { … } object.");
        if (!l.path("title").isTextual() || l.path("title").asText().isBlank()) h.add("\"title\" is missing.");
        for (String f : SERVER_FIELDS)
            if (l.has(f)) h.add("\"" + f + "\" is set by the server. Upload the file instead.");
        if (l.has("scene")) scene(l.get("scene"), h);
        if (l.has("cards") && !l.get("cards").isArray()) h.add("\"cards\" must be a list: [ … ].");
        if (l.has("quiz")) quiz(l.get("quiz"), h);
        return h;
    }

    /** Extra problems that prevent publishing. */
    public static List<String> forPublishing(JsonNode l, boolean videoReady) {
        List<String> h = new ArrayList<>(forSaving(l));
        if (!l.has("scene") && !videoReady) h.add("Add a \"scene\" (animation) or upload a video before publishing.");
        return h;
    }

    private static void scene(JsonNode s, List<String> h) {
        Set<String> ids = new HashSet<>();
        JsonNode nodes = s.path("nodes"), steps = s.path("steps");
        if (!nodes.isArray() || nodes.isEmpty()) h.add("The \"nodes\" list of the scene is empty.");
        else for (JsonNode n : nodes) {
            String id = n.path("id").asText("");
            if (id.isEmpty()) h.add("A node has no \"id\".");
            else if (!ids.add(id)) h.add("This node appears twice: \"" + id + "\".");
            if (!n.path("x").isNumber() || !n.path("y").isNumber()) h.add("\"" + id + "\": \"x\" and \"y\" must be numbers from 0 to 100.");
        }
        Set<String> links = new HashSet<>();
        for (JsonNode v : s.path("links")) {
            String a = v.path(0).asText(), b = v.path(1).asText();
            links.add(a + "-" + b);
            ref(ids, a, "links", h);
            ref(ids, b, "links", h);
        }
        if (!steps.isArray() || steps.isEmpty()) { h.add("The \"steps\" list of the scene is empty."); return; }
        int i = 0;
        for (JsonNode p : steps) {
            String where = "Step " + ++i;
            if (!(p.path("seconds").asDouble(0) > 0)) h.add(where + ": \"seconds\" must be a positive number.");
            for (JsonNode m : p.path("messages")) { ref(ids, m.path("from").asText(), where, h); ref(ids, m.path("to").asText(), where, h); }
            p.path("state").fields().forEachRemaining(e -> {
                ref(ids, e.getKey(), where, h);
                if (!STATES.contains(e.getValue().asText())) h.add(where + ": unknown state \"" + e.getValue().asText() + "\".");
            });
            p.path("value").fieldNames().forEachRemaining(k -> ref(ids, k, where, h));
            p.path("linkState").fieldNames().forEachRemaining(k -> { if (!links.contains(k)) h.add(where + ": no such link: \"" + k + "\"."); });
        }
    }

    private static void quiz(JsonNode q, List<String> h) {
        if (!q.path("question").isTextual()) h.add("The quiz has no \"question\".");
        JsonNode a = q.path("answers");
        if (!a.isArray() || a.size() < 2) h.add("The quiz needs at least two answers.");
        else if (!q.path("correct").isInt() || q.get("correct").asInt() < 1 || q.get("correct").asInt() > a.size())
            h.add("In the quiz, \"correct\" must be a position from 1 to " + a.size() + ".");
    }

    private static void ref(Set<String> ids, String id, String where, List<String> h) {
        if (!ids.contains(id)) h.add(where + ": no such node: \"" + id + "\".");
    }
}
