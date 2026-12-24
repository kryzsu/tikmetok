package tikmetok.video;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import tikmetok.config.AppProperties;
import tikmetok.course.CourseRepository;
import tikmetok.video.VideoJobs.Job;

/**
 * Turns uploaded videos into a file every phone can play: H.264/AAC, at most 720 px
 * wide, with the index at the front so playback starts before the download ends.
 * Without FFmpeg (e.g. on a laptop) the upload is published as it is.
 */
@Component
public class VideoWorker {

    private static final Logger log = LoggerFactory.getLogger(VideoWorker.class);

    private final VideoJobs jobs;
    private final CourseRepository lessons;
    private final AppProperties props;
    private final TransactionTemplate tx;
    private Boolean ffmpeg;

    public VideoWorker(VideoJobs jobs, CourseRepository lessons, AppProperties props, TransactionTemplate tx) {
        this.jobs = jobs;
        this.lessons = lessons;
        this.props = props;
        this.tx = tx;
    }

    @Scheduled(fixedDelayString = "${tikmetok.worker.poll-ms}", initialDelay = 1000)
    public void poll() {
        int stuck = jobs.requeueStuck(props.worker().stuckAfterMinutes());
        if (stuck > 0) log.warn("Requeued {} video job(s) left running by a stopped instance", stuck);
        // Drain the queue, then wait for the next poll
        for (var job = jobs.take(); job.isPresent(); job = jobs.take()) run(job.get());
    }

    void run(Job job) {
        String key = UUID.randomUUID() + ".mp4";
        Path out = props.published().resolve(key);
        try {
            process(props.uploads().resolve(job.sourceKey()), out);
            boolean current = Boolean.TRUE.equals(tx.execute(s -> {
                if (!jobs.done(job.id())) return false;
                lessons.videoReady(job.lessonId(), key);
                return true;
            }));
            if (!current) {
                // A newer upload replaced this one while it was processed
                Files.deleteIfExists(out);
                return;
            }
            Files.deleteIfExists(props.uploads().resolve(job.sourceKey()));
            log.info("Video job {} done: lesson {} now plays {}", job.id(), job.lessonId(), key);
        } catch (Exception e) {
            String error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.warn("Video job {} failed (attempt {}): {}", job.id(), job.attempts(), error);
            try { Files.deleteIfExists(out); } catch (IOException ignored) {}
            if (jobs.failed(job.id(), error, props.worker().maxAttempts())) lessons.videoFailed(job.lessonId(), error);
        }
    }

    private void process(Path in, Path out) throws IOException, InterruptedException {
        if (!Files.exists(in)) throw new IOException("The uploaded file is missing: " + in.getFileName());
        Path part = out.resolveSibling(out.getFileName() + ".part");
        if (hasFfmpeg()) {
            Path logFile = out.resolveSibling(out.getFileName() + ".log");
            Process p = new ProcessBuilder(List.of(props.ffmpeg(), "-nostdin", "-y", "-i", in.toString(),
                    "-vf", "scale='min(720,iw)':-2", "-c:v", "libx264", "-preset", "veryfast", "-crf", "23",
                    "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "128k", "-movflags", "+faststart", "-f", "mp4", part.toString()))
                .redirectErrorStream(true).redirectOutput(logFile.toFile()).start();
            try {
                if (!p.waitFor(30, TimeUnit.MINUTES)) { p.destroyForcibly(); throw new IOException("FFmpeg took longer than 30 minutes"); }
                if (p.exitValue() != 0) throw new IOException("FFmpeg could not read the video: " + lastLine(logFile));
            } finally {
                Files.deleteIfExists(logFile);
            }
        } else {
            Files.copy(in, part, StandardCopyOption.REPLACE_EXISTING);
        }
        Files.move(part, out, StandardCopyOption.ATOMIC_MOVE);
    }

    private synchronized boolean hasFfmpeg() {
        if (ffmpeg == null) {
            try {
                ffmpeg = new ProcessBuilder(props.ffmpeg(), "-version").redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor() == 0;
            } catch (IOException | InterruptedException e) {
                ffmpeg = false;
            }
            if (!ffmpeg) log.warn("FFmpeg not found: uploaded videos are published without conversion");
        }
        return ffmpeg;
    }

    private static String lastLine(Path f) throws IOException {
        var lines = Files.readAllLines(f).stream().filter(s -> !s.isBlank()).toList();
        return lines.isEmpty() ? "no output" : lines.getLast().strip();
    }
}
