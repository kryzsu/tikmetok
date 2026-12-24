package tikmetok.web;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;

import tikmetok.course.CourseRepository;
import tikmetok.course.CourseRepository.Lesson;
import tikmetok.course.CourseService;
import tikmetok.progress.ProgressRepository;
import tikmetok.progress.ProgressRepository.Flags;
import tikmetok.progress.ProgressRepository.Patch;
import tikmetok.progress.ProgressRepository.Progress;

/** The signed-in user's own progress. The user is always the token's subject. */
@RestController
@RequestMapping("/api/progress")
public class ProgressController {

    public record Answer(int answer) {}
    public record Where(String lesson) {}

    private final ProgressRepository progress;
    private final CourseRepository lessons;
    private final CourseService courses;

    public ProgressController(ProgressRepository progress, CourseRepository lessons, CourseService courses) {
        this.progress = progress;
        this.lessons = lessons;
        this.courses = courses;
    }

    @GetMapping
    public Progress get(Authentication auth) {
        return progress.load(auth.getName());
    }

    @PutMapping("/lessons/{slug}")
    public Flags lesson(@PathVariable String slug, @RequestBody Patch patch, Authentication auth) {
        return progress.patch(auth.getName(), visible(slug, auth).id(), patch);
    }

    /** The answer is checked here, so the statistics don't depend on what the browser claims. */
    @PostMapping("/quiz/{slug}")
    public Map<String, Boolean> quiz(@PathVariable String slug, @RequestBody Answer a, Authentication auth) {
        Lesson l = visible(slug, auth);
        JsonNode quiz = courses.parse(l.content()).path("quiz");
        if (!quiz.path("answers").isArray()) throw ApiException.badRequest("This lesson has no quiz.");
        if (a.answer() < 0 || a.answer() >= quiz.get("answers").size()) throw ApiException.badRequest("No such answer.");
        boolean correct = a.answer() + 1 == quiz.path("correct").asInt();
        progress.answer(auth.getName(), l.id(), a.answer(), correct);
        return Map.of("correct", correct);
    }

    @PutMapping("/where")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void where(@RequestBody Where w, Authentication auth) {
        progress.where(auth.getName(), visible(w.lesson(), auth).slug());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(Authentication auth) {
        progress.reset(auth.getName());
    }

    private Lesson visible(String slug, Authentication auth) {
        return lessons.lesson(slug == null ? "" : slug)
            .filter(l -> l.published() || CourseController.isTeacher(auth))
            .orElseThrow(() -> ApiException.notFound("lesson"));
    }
}
