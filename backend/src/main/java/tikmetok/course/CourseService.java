package tikmetok.course;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import tikmetok.course.CourseRepository.Lesson;

/** Turns stored rows into the course the app renders. */
@Service
public class CourseService {

    public record AppChapter(String title, List<String> lessons) {}
    public record AppCourse(String id, String title, int quizEvery, boolean preview,
                            List<AppChapter> chapters, Map<String, JsonNode> lessons) {}

    private final CourseRepository repo;
    private final ObjectMapper json;

    public CourseService(CourseRepository repo, ObjectMapper json) {
        this.repo = repo;
        this.json = json;
    }

    /** Students see published lessons only; with preview, teachers see everything. */
    public AppCourse appCourse(boolean preview) {
        var course = repo.course().orElseThrow(() -> new IllegalStateException("No course in the database"));
        var all = repo.lessons().stream().filter(l -> preview || l.published()).toList();
        var lessons = new LinkedHashMap<String, JsonNode>();
        var chapters = repo.chapters().stream().map(c -> new AppChapter(c.title(), all.stream()
                .filter(l -> l.chapterId() == c.id())
                .peek(l -> lessons.put(l.slug(), appContent(l)))
                .map(Lesson::slug).toList()))
            .filter(c -> !c.lessons().isEmpty())
            .toList();
        return new AppCourse(course.id(), course.title(), course.quizEvery(), preview, chapters, lessons);
    }

    /** The teacher's JSON plus the fields the server owns. */
    public JsonNode appContent(Lesson l) {
        ObjectNode c = (ObjectNode) parse(l.content());
        if (l.videoReady()) c.put("video", "/media/" + l.videoKey());
        if (l.captionsKey() != null) c.put("captionsFile", "/media/" + l.captionsKey());
        return c;
    }

    public JsonNode parse(String content) {
        try {
            return json.readTree(content);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored lesson is not JSON", e);
        }
    }

    public String write(JsonNode content) {
        try {
            return json.writeValueAsString(content);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }
}
