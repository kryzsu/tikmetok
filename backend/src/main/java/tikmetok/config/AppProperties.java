package tikmetok.config;

import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("tikmetok")
public record AppProperties(String authUrl, String clientId, Path mediaDir, String ffmpeg, Worker worker) {
    public record Worker(long pollMs, int maxAttempts, int stuckAfterMinutes) {}

    /** Uploaded originals, never served. */
    public Path uploads() { return mediaDir.resolve("uploads"); }

    /** Processed files, served under /media/. */
    public Path published() { return mediaDir.resolve("published"); }
}
