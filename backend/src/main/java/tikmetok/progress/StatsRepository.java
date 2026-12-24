package tikmetok.progress;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Numbers for the teacher: per lesson, and per user by id and Neptun code. Nothing here returns a name. */
@Repository
public class StatsRepository {

    public record LessonStats(String slug, String title, long seen, long saved, long unclear,
                              long answered, long firstCorrect) {}

    /** One user's totals. answered/correct count each quiz's latest answer since the user's last reset. */
    public record UserStats(String id, String neptun, boolean teacher, long seen, long saved, long unclear,
                            long answered, long correct, OffsetDateTime lastActive) {}

    /** One lesson for one user. firstCorrect: the very first answer; lastCorrect: the latest since the reset. */
    public record UserLesson(String chapter, String slug, String title, boolean published, boolean seen, boolean saved,
                             boolean unclear, long attempts, Boolean firstCorrect, Boolean lastCorrect, OffsetDateTime lastAnswer) {}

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

    public long publishedLessons() {
        return db.sql("select count(*) from lesson where published").query(Long.class).single();
    }

    /** Everyone who has opened the app or left any progress, most recently active first. */
    public List<UserStats> perUser() {
        return users(null);
    }

    public Optional<UserStats> user(String id) {
        return users(id).stream().findFirst();
    }

    private List<UserStats> users(String only) {
        return db.sql("""
            with users as (
              select user_id from app_user union select user_id from lesson_progress
              union select user_id from quiz_answer union select user_id from user_state),
            latest as (
              select distinct on (a.user_id, a.lesson_id) a.user_id, a.correct
              from quiz_answer a left join user_state s on s.user_id = a.user_id
              where a.answered_at > coalesce(s.reset_at, 'epoch')
              order by a.user_id, a.lesson_id, a.answered_at desc, a.id desc)
            select u.user_id as id, au.neptun, coalesce(au.teacher, false) as teacher,
                   (select count(*) from lesson_progress p where p.user_id = u.user_id and p.seen) as seen,
                   (select count(*) from lesson_progress p where p.user_id = u.user_id and p.saved) as saved,
                   (select count(*) from lesson_progress p where p.user_id = u.user_id and p.unclear) as unclear,
                   (select count(*) from latest l where l.user_id = u.user_id) as answered,
                   (select count(*) from latest l where l.user_id = u.user_id and l.correct) as correct,
                   greatest(au.last_seen,
                            (select max(updated_at) from lesson_progress p where p.user_id = u.user_id),
                            (select max(answered_at) from quiz_answer q where q.user_id = u.user_id)) as last_active
            from users u left join app_user au on au.user_id = u.user_id
            where cast(:only as text) is null or u.user_id = cast(:only as text)
            order by last_active desc nulls last, u.user_id""")
            .param("only", only).query(UserStats.class).list();
    }

    /** Every lesson of the course in order, with this user's progress on it. */
    public List<UserLesson> lessonsOf(String id) {
        return db.sql("""
            with mine as (select lesson_id, correct, answered_at, id from quiz_answer where user_id = :user),
            since as (select coalesce((select reset_at from user_state where user_id = :user), 'epoch') as t)
            select c.title as chapter, l.slug, l.content ->> 'title' as title, l.published,
                   coalesce(p.seen, false) as seen, coalesce(p.saved, false) as saved, coalesce(p.unclear, false) as unclear,
                   (select count(*) from mine m where m.lesson_id = l.id) as attempts,
                   (select m.correct from mine m where m.lesson_id = l.id order by m.answered_at, m.id limit 1) as first_correct,
                   (select m.correct from mine m, since s where m.lesson_id = l.id and m.answered_at > s.t
                    order by m.answered_at desc, m.id desc limit 1) as last_correct,
                   (select max(m.answered_at) from mine m where m.lesson_id = l.id) as last_answer
            from lesson l join chapter c on c.id = l.chapter_id
            left join lesson_progress p on p.lesson_id = l.id and p.user_id = :user
            order by c.position, l.position""")
            .param("user", id).query(UserLesson.class).list();
    }

    public Optional<String> where(String id) {
        return db.sql("select where_lesson from user_state where user_id = ?").param(id).query(String.class).optional();
    }
}
