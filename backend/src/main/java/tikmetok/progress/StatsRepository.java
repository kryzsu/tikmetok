package tikmetok.progress;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Counts per lesson for the teacher. Nothing here names a student. */
@Repository
public class StatsRepository {

    public record LessonStats(String slug, String title, long seen, long saved, long unclear,
                              long answered, long firstCorrect) {}

    private final JdbcClient db;

    public StatsRepository(JdbcClient db) { this.db = db; }

    public List<LessonStats> perLesson() {
        return db.sql("""
            with first_answer as (
              select distinct on (user_id, lesson_id) lesson_id, correct
              from quiz_answer order by user_id, lesson_id, answered_at, id)
            select l.slug, l.content ->> 'title' as title,
                   (select count(*) from lesson_progress p where p.lesson_id = l.id and p.seen) as seen,
                   (select count(*) from lesson_progress p where p.lesson_id = l.id and p.saved) as saved,
                   (select count(*) from lesson_progress p where p.lesson_id = l.id and p.unclear) as unclear,
                   (select count(*) from first_answer f where f.lesson_id = l.id) as answered,
                   (select count(*) from first_answer f where f.lesson_id = l.id and f.correct) as first_correct
            from lesson l join chapter c on c.id = l.chapter_id
            order by c.position, l.position""").query(LessonStats.class).list();
    }
}
