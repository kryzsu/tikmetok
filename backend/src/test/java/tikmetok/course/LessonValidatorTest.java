package tikmetok.course;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

class LessonValidatorTest {

    final ObjectMapper json = new ObjectMapper();

    JsonNode read(String s) throws Exception { return json.readTree(s); }

    @Test
    void aDraftNeedsOnlyATitle() throws Exception {
        assertThat(LessonValidator.forSaving(read("{\"title\":\"A\"}"))).isEmpty();
        assertThat(LessonValidator.forPublishing(read("{\"title\":\"A\"}"), false)).hasSize(1);
        assertThat(LessonValidator.forPublishing(read("{\"title\":\"A\"}"), true)).isEmpty();
    }

    @Test
    void sceneReferencesMustExist() throws Exception {
        var h = LessonValidator.forSaving(read("""
            {"title":"A","scene":{"nodes":[{"id":"a","x":1,"y":2},{"id":"a","x":1,"y":2}],
             "links":[["a","b"]],
             "steps":[{"seconds":0,"state":{"a":"angry"},"linkState":{"a-c":"broken"}}]}}"""));
        assertThat(h).containsExactly(
            "This node appears twice: \"a\".",
            "links: no such node: \"b\".",
            "Step 1: \"seconds\" must be a positive number.",
            "Step 1: unknown state \"angry\".",
            "Step 1: no such link: \"a-c\".");
    }

    @Test
    void quizCorrectCountsFromOne() throws Exception {
        assertThat(LessonValidator.forSaving(read("{\"title\":\"A\",\"quiz\":{\"question\":\"?\",\"answers\":[\"x\",\"y\"],\"correct\":0}}")))
            .containsExactly("In the quiz, \"correct\" must be a position from 1 to 2.");
        assertThat(LessonValidator.forSaving(read("{\"title\":\"A\",\"quiz\":{\"question\":\"?\",\"answers\":[\"x\",\"y\"],\"correct\":2}}"))).isEmpty();
    }

    @Test
    void everySeedLessonIsValid() throws Exception {
        for (String slug : new String[] {"01-why-distribute", "02-lost-response", "03-idempotency", "04-cap", "05-saga", "06-lost-update", "07-load-balancer", "08-kafka-at-most-once", "09-kafka-at-least-once", "10-autoscale-requests", "11-autoscale-events",
                "12-docker-image-container", "13-docker-layers", "14-docker-volumes", "15-docker-networking",
                "16-docker-first-container", "17-docker-run-options", "18-docker-compose",
                "19-docker-publish", "20-docker-pull-run", "21-tiers-dental-practice",
                "22-p2p", "23-hybrid-p2p"})
            try (var in = getClass().getResourceAsStream("/seed/lessons/" + slug + ".json")) {
                assertThat(LessonValidator.forPublishing(json.readTree(in), false)).as(slug).isEmpty();
            }
    }
}
