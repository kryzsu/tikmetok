package tikmetok.video;

import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** The job queue in the video_job table. */
@Repository
public class VideoJobs {

    public record Job(long id, long lessonId, String sourceKey, int attempts) {}

    private final JdbcClient db;

    public VideoJobs(JdbcClient db) { this.db = db; }

    /** A new upload replaces any job still waiting for the same lesson. */
    @Transactional
    public long enqueue(long lessonId, String sourceKey) {
        db.sql("update video_job set status = 'CANCELLED', updated_at = now() where lesson_id = ? and status in ('PENDING', 'RUNNING')")
            .param(lessonId).update();
        return db.sql("insert into video_job (lesson_id, source_key) values (?, ?) returning id")
            .params(lessonId, sourceKey).query(Long.class).single();
    }

    /**
     * Takes the oldest waiting job. SKIP LOCKED lets several instances poll at once
     * without waiting on each other or taking the same job.
     */
    @Transactional
    public Optional<Job> take() {
        return db.sql("""
            update video_job set status = 'RUNNING', attempts = attempts + 1, updated_at = now()
            where id = (select id from video_job where status = 'PENDING' order by id limit 1 for update skip locked)
            returning id, lesson_id, source_key, attempts""").query(Job.class).optional();
    }

    /**
     * Finishes a job, unless it was cancelled meanwhile by a newer upload.
     * Returns whether the result still counts.
     */
    public boolean done(long id) {
        return db.sql("update video_job set status = 'DONE', error = null, updated_at = now() where id = ? and status = 'RUNNING'")
            .param(id).update() == 1;
    }

    /** Puts the job back in the queue, or gives up after the last attempt. Returns true if it gave up. */
    public boolean failed(long id, String error, int maxAttempts) {
        return db.sql("""
            update video_job set error = :error, updated_at = now(),
                   status = case when attempts >= :max then 'FAILED' else 'PENDING' end
            where id = :id and status = 'RUNNING'
            returning status""").param("error", error).param("max", maxAttempts).param("id", id)
            .query(String.class).optional().map("FAILED"::equals).orElse(false);
    }

    /** Jobs left RUNNING by an instance that crashed go back to the queue. */
    public int requeueStuck(int minutes) {
        return db.sql("""
            update video_job set status = 'PENDING', updated_at = now()
            where status = 'RUNNING' and updated_at < now() - make_interval(mins => ?)""").param(minutes).update();
    }

    public boolean isCurrent(long id) {
        return db.sql("select count(*) from video_job where id = ? and status = 'RUNNING'").param(id).query(Long.class).single() > 0;
    }
}
