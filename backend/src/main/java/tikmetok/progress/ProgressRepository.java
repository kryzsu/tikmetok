package tikmetok.progress;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ProgressRepository {

    public record Flags(boolean seen, boolean saved, boolean unclear) {}
    public record Patch(Boolean seen, Boolean saved, Boolean unclear) {}
    /** Same shape as the progress object of the app. */
    public record Progress(Map<String, Flags> lesson, Map<String, Integer> quiz, Map<String, Boolean> right, String where) {}

    private final JdbcClient db;

    public ProgressRepository(JdbcClient db) { this.db = db; }

    public Progress load(String user) {
        var lesson = new LinkedHashMap<String, Flags>();
        db.sql("""
            select l.slug, p.seen, p.saved, p.unclear from lesson_progress p join lesson l on l.id = p.lesson_id
            where p.user_id = ?""").param(user)
            .query((rs, i) -> lesson.put(rs.getString(1), new Flags(rs.getBoolean(2), rs.getBoolean(3), rs.getBoolean(4)))).list();
        var quiz = new LinkedHashMap<String, Integer>();
        var right = new LinkedHashMap<String, Boolean>();
        // The latest answer per lesson since the last reset
        db.sql("""
            select distinct on (a.lesson_id) l.slug, a.answer, a.correct
            from quiz_answer a join lesson l on l.id = a.lesson_id
            where a.user_id = :user and a.answered_at > coalesce((select reset_at from user_state where user_id = :user), 'epoch')
            order by a.lesson_id, a.answered_at desc, a.id desc""").param("user", user)
            .query((rs, i) -> {
                quiz.put(rs.getString(1), rs.getInt(2));
                return right.put(rs.getString(1), rs.getBoolean(3));
            }).list();
        String where = db.sql("select where_lesson from user_state where user_id = ?").param(user)
            .query(String.class).optional().orElse(null);
        return new Progress(lesson, quiz, right, where);
    }

    /** Only the given flags change; the others keep their value. */
    public Flags patch(String user, long lessonId, Patch p) {
        return db.sql("""
            insert into lesson_progress as p (user_id, lesson_id, seen, saved, unclear)
            values (:user, :lesson, coalesce(cast(:seen as boolean), false), coalesce(cast(:saved as boolean), false), coalesce(cast(:unclear as boolean), false))
            on conflict (user_id, lesson_id) do update set
              seen = coalesce(cast(:seen as boolean), p.seen), saved = coalesce(cast(:saved as boolean), p.saved),
              unclear = coalesce(cast(:unclear as boolean), p.unclear), updated_at = now()
            returning seen, saved, unclear""")
            .param("user", user).param("lesson", lessonId)
            .param("seen", p.seen()).param("saved", p.saved()).param("unclear", p.unclear())
            .query(Flags.class).single();
    }

    public void answer(String user, long lessonId, int answer, boolean correct) {
        db.sql("insert into quiz_answer (user_id, lesson_id, answer, correct) values (?, ?, ?, ?)")
            .params(user, lessonId, answer, correct).update();
    }

    public void where(String user, String slug) {
        db.sql("""
            insert into user_state (user_id, where_lesson) values (?, ?)
            on conflict (user_id) do update set where_lesson = excluded.where_lesson""").params(user, slug).update();
    }

    /** Starts over. Earlier answers stay for the statistics but no longer count for the user. */
    @Transactional
    public void reset(String user) {
        db.sql("delete from lesson_progress where user_id = ?").param(user).update();
        db.sql("""
            insert into user_state (user_id, where_lesson, reset_at) values (?, null, clock_timestamp())
            on conflict (user_id) do update set where_lesson = null, reset_at = excluded.reset_at""").param(user).update();
    }
}
