package tikmetok.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.time.Duration;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final AppProperties props;

    public WebConfig(AppProperties props) throws IOException {
        this.props = props;
        Files.createDirectories(props.uploads());
        Files.createDirectories(props.published());
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // Processed files never change (each upload gets a new key), so they cache forever.
        // The resource handler answers Range requests, which video seeking needs.
        try {
            registry.addResourceHandler("/media/**")
                .addResourceLocations(props.published().toAbsolutePath().toUri().toURL().toString())
                .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
