package tikmetok.course;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class CourseRepository {

    public record Course(String id, String title, int quizEvery) {}
    public record Chapter(long id, String title, int position) {}
    public record Lesson(long id, String slug, long chapterId, int position, String content, boolean published,
                         String videoStatus, String videoKey, String videoError, String captionsKey, OffsetDateTime updatedAt) {
        public boolean videoReady() { return "READY".equals(videoStatus); }
    }

    private static final String LESSON = """
        select id, slug, chapter_id, position, content::text as content, published,
               video_status, video_key, video_error, captions_key, updated_at from lesson""";

    private final JdbcClient db;

    public CourseRepository(JdbcClient db) { this.db = db; }

    /* ---------- reading ---------- */

    /** The MVP serves one course; several courses come in a later phase. */
    public Optional<Course> course() {
        return db.sql("select id, title, quiz_every from course order by id limit 1").query(Course.class).optional();
    }

    public List<Chapter> chapters() {
        return db.sql("select id, title, position from chapter order by position, id").query(Chapter.class).list();
    }

    public List<Lesson> lessons() {
        return db.sql(LESSON + " order by position, id").query(Lesson.class).list();
    }

    public Optional<Lesson> lesson(String slug) {
        return db.sql(LESSON + " where slug = ?").param(slug).query(Lesson.class).optional();
    }

    public Optional<Lesson> lesson(long id) {
        return db.sql(LESSON + " where id = ?").param(id).query(Lesson.class).optional();
    }

    public boolean chapterExists(long id) {
        return db.sql("select count(*) from chapter where id = ?").param(id).query(Long.class).single() > 0;
    }

    /* ---------- course and chapters ---------- */

    public void createCourse(String id, String title, int quizEvery) {
        db.sql("insert into course (id, title, quiz_every) values (?, ?, ?)").params(id, title, quizEvery).update();
    }

    public long createChapter(String title) {
        return db.sql("""
            insert into chapter (course_id, title, position)
            select (select id from course order by id limit 1), ?, coalesce(max(position), 0) + 1 from chapter
            returning id""").param(title).query(Long.class).single();
    }

    public boolean renameChapter(long id, String title) {
        return db.sql("update chapter set title = ? where id = ?").params(title, id).update() == 1;
    }

    public boolean deleteChapter(long id) {
        return db.sql("delete from chapter where id = ?").param(id).update() == 1;
    }

    /** Swaps the chapter with its neighbour above (-1) or below (+1). */
    @Transactional
    public void moveChapter(long id, int direction) {
        swap("chapter", id, direction, "true");
    }

    /* ---------- lessons ---------- */

    public long createLesson(long chapterId, String slug, String content) {
        return db.sql("""
            insert into lesson (slug, chapter_id, position, content)
            select :slug, :chapter, coalesce(max(position), 0) + 1, cast(:content as json) from lesson where chapter_id = :chapter
            returning id""").param("slug", slug).param("chapter", chapterId).param("content", content).query(Long.class).single();
    }

    public void updateContent(long id, String content) {
        db.sql("update lesson set content = cast(? as json), updated_at = now() where id = ?").params(content, id).update();
    }

    public void setPublished(long id, boolean published) {
        db.sql("update lesson set published = ?, updated_at = now() where id = ?").params(published, id).update();
    }

    /** Puts the lesson at the end of another chapter. */
    public void changeChapter(long id, long chapterId) {
        db.sql("""
            update lesson set chapter_id = :chapter, updated_at = now(),
                   position = (select coalesce(max(position), 0) + 1 from lesson where chapter_id = :chapter)
            where id = :id""").param("chapter", chapterId).param("id", id).update();
    }

    @Transactional
    public void moveLesson(long id, int direction) {
        swap("lesson", id, direction, "chapter_id = (select chapter_id from lesson where id = :id)");
    }

    public void deleteLesson(long id) {
        db.sql("delete from lesson where id = ?").param(id).update();
    }

    /* ---------- video ---------- */

    public void videoProcessing(long id) {
        db.sql("update lesson set video_status = 'PROCESSING', video_error = null, updated_at = now() where id = ?").param(id).update();
    }

    public void videoReady(long id, String key) {
        db.sql("update lesson set video_status = 'READY', video_key = ?, video_error = null, updated_at = now() where id = ?").params(key, id).update();
    }

    public void videoFailed(long id, String error) {
        db.sql("update lesson set video_status = 'FAILED', video_error = ?, updated_at = now() where id = ?").params(error, id).update();
    }

    public void captions(long id, String key) {
        db.sql("update lesson set captions_key = ?, updated_at = now() where id = ?").params(key, id).update();
    }

    /* ---------- helpers ---------- */

    private void swap(String table, long id, int direction, String sameGroup) {
        String cmp = direction < 0 ? "<" : ">", order = direction < 0 ? "desc" : "asc";
        Optional<Long> other = db.sql("""
            select id from %1$s
            where %2$s and position %3$s (select position from %1$s where id = :id)
            order by position %4$s limit 1""".formatted(table, sameGroup, cmp, order))
            .param("id", id).query(Long.class).optional();
        other.ifPresent(o -> db.sql("""
            update %1$s t set position = s.position
            from (select a.id, b.position from %1$s a, %1$s b
                  where (a.id, b.id) in ((:a, :b), (:b, :a))) s
            where t.id = s.id""".formatted(table)).param("a", id).param("b", o).update());
    }
}
