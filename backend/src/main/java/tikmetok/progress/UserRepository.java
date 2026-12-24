package tikmetok.progress;

import java.util.Locale;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Remembers who each user id belongs to. Names stay in the database; teachers see only the id and the Neptun code. */
@Repository
public class UserRepository {

    private final JdbcClient db;

    public UserRepository(JdbcClient db) { this.db = db; }

    /** Thrown when another account already has this Neptun code. */
    public static class NeptunTaken extends RuntimeException {}

    /** Called when the user opens the app: stores the current name, Neptun code and the time of the visit. */
    public void visit(String id, String username, String name, String neptun, boolean teacher) {
        String code = neptun == null || neptun.isBlank() ? null : neptun.trim().toUpperCase(Locale.ROOT);
        try {
            db.sql("""
                insert into app_user (user_id, username, name, neptun, teacher) values (?, ?, ?, ?, ?)
                on conflict (user_id) do update set username = excluded.username, name = excluded.name,
                  neptun = excluded.neptun, teacher = excluded.teacher, last_seen = now()""")
                .params(id, username, name, code, teacher).update();
        } catch (DuplicateKeyException e) {
            throw new NeptunTaken();
        }
    }
}
