package tikmetok.course;

import java.io.IOException;
import java.io.InputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Loads the first course from resources/seed when the database is empty. */
@Component
public class Seeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(Seeder.class);

    private final CourseRepository repo;
    private final ObjectMapper json;

    public Seeder(CourseRepository repo, ObjectMapper json) {
        this.repo = repo;
        this.json = json;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) throws IOException {
        if (repo.course().isPresent()) return;
        JsonNode course = read("seed/course.json");
        repo.createCourse(course.get("id").asText(), course.get("title").asText(), course.path("quizEvery").asInt(3));
        int count = 0;
        for (JsonNode ch : course.get("chapters")) {
            long chapter = repo.createChapter(ch.get("title").asText());
            for (JsonNode slug : ch.get("lessons")) {
                long id = repo.createLesson(chapter, slug.asText(), json.writeValueAsString(read("seed/lessons/" + slug.asText() + ".json")));
                repo.setPublished(id, true);
                count++;
            }
        }
        log.info("Seeded course '{}' with {} lessons", course.get("title").asText(), count);
    }

    private JsonNode read(String path) throws IOException {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return json.readTree(in);
        }
    }
}
