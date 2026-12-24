package tikmetok.web;

import java.util.List;
import java.util.Map;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import tikmetok.config.AppProperties;
import tikmetok.config.SecurityConfig;
import tikmetok.course.CourseService;
import tikmetok.course.CourseService.AppCourse;

@RestController
@RequestMapping("/api")
public class CourseController {

    public record Me(String name, List<String> roles) {}

    private final CourseService courses;
    private final AppProperties props;

    public CourseController(CourseService courses, AppProperties props) {
        this.courses = courses;
        this.props = props;
    }

    /** What the pages need to log in. Public. */
    @GetMapping("/config")
    public Map<String, String> config() {
        return Map.of("authUrl", props.authUrl(), "clientId", props.clientId());
    }

    @GetMapping("/me")
    public Me me(@AuthenticationPrincipal Jwt jwt, Authentication auth) {
        return new Me(jwt.getClaimAsString("preferred_username"), roles(auth));
    }

    /** The whole course in one response: a course is small, and the feed needs all of it. */
    @GetMapping("/course")
    public AppCourse course(@RequestParam(defaultValue = "false") boolean preview, Authentication auth) {
        return courses.appCourse(preview && isTeacher(auth));
    }

    static boolean isTeacher(Authentication auth) {
        return roles(auth).contains(SecurityConfig.TEACHER);
    }

    private static List<String> roles(Authentication auth) {
        return auth.getAuthorities().stream().map(GrantedAuthority::getAuthority)
            .filter(a -> a.startsWith("ROLE_")).map(a -> a.substring(5)).toList();
    }
}
