package tikmetok.web;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.fasterxml.jackson.databind.JsonNode;

import tikmetok.config.AppProperties;
import tikmetok.course.CourseRepository;
import tikmetok.course.CourseRepository.Lesson;
import tikmetok.course.CourseService;
import tikmetok.course.LessonValidator;
import tikmetok.progress.StatsRepository;
import tikmetok.progress.StatsRepository.LessonStats;
import tikmetok.progress.StatsRepository.UserLesson;
import tikmetok.progress.StatsRepository.UserStats;
import tikmetok.video.VideoJobs;

/** Everything the teacher page does. Only the teacher role gets here (see SecurityConfig). */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    public record AdminLesson(String slug, long chapterId, String title, boolean published, String videoStatus,
                              String videoError, String video, String captions, OffsetDateTime updatedAt,
                              JsonNode content, List<String> problems) {}
    public record AdminChapter(long id, String title, List<AdminLesson> lessons) {}
    public record AdminCourse(String id, String title, List<AdminChapter> chapters) {}

    public record Title(String title) {}
    public record Move(int direction) {}
    public record NewLesson(long chapterId, String slug, JsonNode content) {}
    public record Content(JsonNode content) {}
    public record Published(boolean published) {}
    public record ChapterRef(long chapterId) {}
    /** Users appear by id and Neptun code: names stay in the database. */
    public record Users(long publishedLessons, List<UserStats> users) {}
    public record UserDetail(long publishedLessons, UserStats user, String where, List<UserLesson> lessons) {}

    private static final Pattern SLUG = Pattern.compile("[a-z0-9][a-z0-9-]{0,62}");
    private static final Set<String> VIDEO_TYPES = Set.of("mp4", "m4v", "mov", "webm");

    private final CourseRepository repo;
    private final CourseService courses;
    private final StatsRepository stats;
    private final VideoJobs jobs;
    private final AppProperties props;

    public AdminController(CourseRepository repo, CourseService courses, StatsRepository stats, VideoJobs jobs, AppProperties props) {
        this.repo = repo;
        this.courses = courses;
        this.stats = stats;
        this.jobs = jobs;
        this.props = props;
    }

    /* ---------- reading ---------- */

    @GetMapping("/course")
    public AdminCourse course() {
        var course = repo.course().orElseThrow(() -> ApiException.notFound("course"));
        var lessons = repo.lessons();
        return new AdminCourse(course.id(), course.title(), repo.chapters().stream()
            .map(c -> new AdminChapter(c.id(), c.title(), lessons.stream().filter(l -> l.chapterId() == c.id()).map(this::admin).toList()))
            .toList());
    }

    @GetMapping("/lessons/{slug}")
    public AdminLesson lesson(@PathVariable String slug) {
        return admin(find(slug));
    }

    @GetMapping("/stats")
    public List<LessonStats> stats() {
        return stats.perLesson();
    }

    @GetMapping("/users")
    public Users users() {
        return new Users(stats.publishedLessons(), stats.perUser());
    }

    @GetMapping("/users/{id}")
    public UserDetail user(@PathVariable String id) {
        UserStats u = stats.user(id).orElseThrow(() -> ApiException.notFound("user"));
        return new UserDetail(stats.publishedLessons(), u, stats.where(id).orElse(null), stats.lessonsOf(id));
    }

    /* ---------- chapters ---------- */

    @PostMapping("/chapters")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> createChapter(@RequestBody Title t) {
        return Map.of("id", repo.createChapter(title(t)));
    }

    @PutMapping("/chapters/{id}")
    public void renameChapter(@PathVariable long id, @RequestBody Title t) {
        if (!repo.renameChapter(id, title(t))) throw ApiException.notFound("chapter");
    }

    @PostMapping("/chapters/{id}/move")
    public void moveChapter(@PathVariable long id, @RequestBody Move m) {
        repo.moveChapter(id, m.direction());
    }

    @DeleteMapping("/chapters/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteChapter(@PathVariable long id) {
        if (repo.lessons().stream().anyMatch(l -> l.chapterId() == id))
            throw ApiException.conflict("Move or delete the lessons of this chapter first.");
        if (!repo.deleteChapter(id)) throw ApiException.notFound("chapter");
    }

    /* ---------- lessons ---------- */

    @PostMapping("/lessons")
    @ResponseStatus(HttpStatus.CREATED)
    public AdminLesson createLesson(@RequestBody NewLesson n) {
        if (n.slug() == null || !SLUG.matcher(n.slug()).matches())
            throw ApiException.badRequest("The lesson id may only contain lowercase letters, digits and hyphens, e.g. 06-two-phase-commit.");
        if (!repo.chapterExists(n.chapterId())) throw ApiException.notFound("chapter");
        check(LessonValidator.forSaving(n.content()));
        try {
            repo.createLesson(n.chapterId(), n.slug(), courses.write(n.content()));
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("A lesson with the id \"" + n.slug() + "\" already exists.");
        }
        return lesson(n.slug());
    }

    @PutMapping("/lessons/{slug}")
    public AdminLesson saveLesson(@PathVariable String slug, @RequestBody Content c) {
        Lesson l = find(slug);
        // A published lesson must stay playable after the change
        check(l.published() ? LessonValidator.forPublishing(c.content(), l.videoReady()) : LessonValidator.forSaving(c.content()));
        repo.updateContent(l.id(), courses.write(c.content()));
        return lesson(slug);
    }

    @PutMapping("/lessons/{slug}/published")
    public AdminLesson publish(@PathVariable String slug, @RequestBody Published p) {
        Lesson l = find(slug);
        if (p.published()) check(LessonValidator.forPublishing(courses.parse(l.content()), l.videoReady()));
        repo.setPublished(l.id(), p.published());
        return lesson(slug);
    }

    @PutMapping("/lessons/{slug}/chapter")
    public AdminLesson changeChapter(@PathVariable String slug, @RequestBody ChapterRef c) {
        Lesson l = find(slug);
        if (!repo.chapterExists(c.chapterId())) throw ApiException.notFound("chapter");
        if (l.chapterId() != c.chapterId()) repo.changeChapter(l.id(), c.chapterId());
        return lesson(slug);
    }

    @PostMapping("/lessons/{slug}/move")
    public void moveLesson(@PathVariable String slug, @RequestBody Move m) {
        repo.moveLesson(find(slug).id(), m.direction());
    }

    @DeleteMapping("/lessons/{slug}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteLesson(@PathVariable String slug) {
        repo.deleteLesson(find(slug).id());
    }

    /* ---------- files ---------- */

    /** Stores the upload and queues it for processing; the lesson shows PROCESSING until then. */
    @PostMapping("/lessons/{slug}/video")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Transactional
    public AdminLesson uploadVideo(@PathVariable String slug, @RequestParam("file") MultipartFile file) throws IOException {
        Lesson l = find(slug);
        String ext = extension(file);
        if (file.isEmpty() || !VIDEO_TYPES.contains(ext))
            throw ApiException.badRequest("Upload an MP4, MOV, M4V or WebM video.");
        String key = UUID.randomUUID() + "." + ext;
        try (InputStream in = file.getInputStream()) {
            Files.copy(in, props.uploads().resolve(key), StandardCopyOption.REPLACE_EXISTING);
        }
        jobs.enqueue(l.id(), key);
        repo.videoProcessing(l.id());
        return lesson(slug);
    }

    @PostMapping("/lessons/{slug}/captions")
    public AdminLesson uploadCaptions(@PathVariable String slug, @RequestParam("file") MultipartFile file) throws IOException {
        Lesson l = find(slug);
        String text = new String(file.getBytes(), StandardCharsets.UTF_8).replaceFirst("^﻿", "");
        if (!"vtt".equals(extension(file)) || !text.startsWith("WEBVTT"))
            throw ApiException.badRequest("Captions must be a WebVTT file (.vtt) that starts with WEBVTT.");
        String key = UUID.randomUUID() + ".vtt";
        Files.writeString(props.published().resolve(key), text);
        repo.captions(l.id(), key);
        return lesson(slug);
    }

    @DeleteMapping("/lessons/{slug}/captions")
    public AdminLesson removeCaptions(@PathVariable String slug) {
        repo.captions(find(slug).id(), null);
        return lesson(slug);
    }

    /* ---------- helpers ---------- */

    private AdminLesson admin(Lesson l) {
        JsonNode content = courses.parse(l.content());
        return new AdminLesson(l.slug(), l.chapterId(), content.path("title").asText(l.slug()), l.published(),
            l.videoStatus(), l.videoError(), l.videoReady() ? "/media/" + l.videoKey() : null,
            l.captionsKey() == null ? null : "/media/" + l.captionsKey(), l.updatedAt(), content,
            LessonValidator.forPublishing(content, l.videoReady()));
    }

    private Lesson find(String slug) {
        return repo.lesson(slug).orElseThrow(() -> ApiException.notFound("lesson"));
    }

    private static void check(List<String> problems) {
        if (!problems.isEmpty()) throw ApiException.badRequest(problems);
    }

    private static String title(Title t) {
        if (t == null || !StringUtils.hasText(t.title())) throw ApiException.badRequest("The title is empty.");
        return t.title().strip();
    }

    private static String extension(MultipartFile f) {
        String ext = StringUtils.getFilenameExtension(f.getOriginalFilename());
        return ext == null ? "" : ext.toLowerCase(Locale.ROOT);
    }
}
