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
        JsonNode course;
        try (var in = getClass().getResourceAsStream("/seed/course.json")) { course = json.readTree(in); }
        int count = 0;
        for (JsonNode chapter : course.get("chapters"))
            for (JsonNode lesson : chapter.get("lessons")) {
                String slug = lesson.asText();
                try (var in = getClass().getResourceAsStream("/seed/lessons/" + slug + ".json")) {
                    assertThat(in).as(slug + ".json exists").isNotNull();
                    assertThat(LessonValidator.forPublishing(json.readTree(in), false)).as(slug).isEmpty();
                }
                count++;
            }
        assertThat(count).isEqualTo(62);
    }
}
