package tikmetok;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.jayway.jsonpath.JsonPath;

import tikmetok.config.AppProperties;
import tikmetok.video.VideoWorker;

@SpringBootTest(properties = {
    "tikmetok.media-dir=target/test-media",
    "tikmetok.ffmpeg=no-such-ffmpeg",   // forces the copy path, so the test needs no FFmpeg
    "tikmetok.worker.poll-ms=3600000"   // the test runs the worker itself
})
@AutoConfigureMockMvc
@Testcontainers
class ApiTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:16");

    @Autowired MockMvc mvc;
    @Autowired VideoWorker worker;
    @Autowired AppProperties props;

    static RequestPostProcessor student(String sub) {
        return jwt().jwt(j -> j.subject(sub).claim("preferred_username", sub)).authorities(new SimpleGrantedAuthority("ROLE_student"));
    }

    static RequestPostProcessor teacher() {
        return jwt().jwt(j -> j.subject("t1").claim("preferred_username", "teacher"))
            .authorities(new SimpleGrantedAuthority("ROLE_teacher"), new SimpleGrantedAuthority("ROLE_student"));
    }

    static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder b, String body) {
        return b.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    long firstChapter() throws Exception {
        String body = mvc.perform(get("/api/admin/course").with(teacher())).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.chapters[0].id")).longValue();
    }

    @Test
    void theSeededCourseNeedsASignedInUser() throws Exception {
        mvc.perform(get("/api/course")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/config")).andExpect(status().isOk()).andExpect(jsonPath("$.clientId").value("tikmetok-web"));
        mvc.perform(get("/api/course").with(student("s0")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.title").value("Distributed Applications"))
            .andExpect(jsonPath("$.chapters[0].lessons[0]").value("01-why-distribute"))
            .andExpect(jsonPath("$.lessons['02-lost-response'].quiz.correct").value(3));
    }

    @Test
    void studentsCannotUseTheTeacherApi() throws Exception {
        mvc.perform(get("/api/admin/course").with(student("s0"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/course").with(teacher())).andExpect(status().isOk());
    }

    @Test
    void theServerDecidesWhetherAQuizAnswerIsRight() throws Exception {
        String s = "s-quiz";
        mvc.perform(json(post("/api/progress/quiz/03-idempotency"), "{\"answer\":1}").with(student(s)))
            .andExpect(jsonPath("$.correct").value(false));
        mvc.perform(json(post("/api/progress/quiz/03-idempotency"), "{\"answer\":0}").with(student(s)))
            .andExpect(jsonPath("$.correct").value(true));
        mvc.perform(json(post("/api/progress/quiz/03-idempotency"), "{\"answer\":7}").with(student(s)))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/progress").with(student(s)))
            .andExpect(jsonPath("$.quiz['03-idempotency']").value(0))
            .andExpect(jsonPath("$.right['03-idempotency']").value(true));

        // Starting over clears the user's view, but statistics keep the first attempt
        mvc.perform(delete("/api/progress").with(student(s))).andExpect(status().isNoContent());
        mvc.perform(get("/api/progress").with(student(s))).andExpect(jsonPath("$.quiz").isEmpty());
        String stats = mvc.perform(get("/api/admin/stats").with(teacher())).andReturn().getResponse().getContentAsString();
        assertThat((java.util.List<Integer>) JsonPath.read(stats, "$[?(@.slug=='03-idempotency')].answered")).containsExactly(1);
        assertThat((java.util.List<Integer>) JsonPath.read(stats, "$[?(@.slug=='03-idempotency')].firstCorrect")).containsExactly(0);
    }

    @Test
    void progressFlagsChangeOneAtATime() throws Exception {
        String s = "s-flags";
        mvc.perform(json(put("/api/progress/lessons/04-cap"), "{\"seen\":true}").with(student(s))).andExpect(jsonPath("$.seen").value(true));
        mvc.perform(json(put("/api/progress/lessons/04-cap"), "{\"unclear\":true}").with(student(s)))
            .andExpect(jsonPath("$.seen").value(true)).andExpect(jsonPath("$.unclear").value(true)).andExpect(jsonPath("$.saved").value(false));
        mvc.perform(get("/api/progress").with(student("someone-else"))).andExpect(jsonPath("$.lesson").isEmpty());
    }

    @Test
    void aDraftIsHiddenUntilItCanPlay() throws Exception {
        long chapter = firstChapter();
        mvc.perform(json(post("/api/admin/lessons"), "{\"chapterId\":" + chapter + ",\"slug\":\"Bad Id\",\"content\":{\"title\":\"x\"}}").with(teacher()))
            .andExpect(status().isBadRequest());
        mvc.perform(json(post("/api/admin/lessons"), "{\"chapterId\":" + chapter + ",\"slug\":\"t-draft\",\"content\":{\"title\":\"Draft\",\"video\":\"/x.mp4\"}}").with(teacher()))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0]").value("\"video\" is set by the server. Upload the file instead."));
        mvc.perform(json(post("/api/admin/lessons"), "{\"chapterId\":" + chapter + ",\"slug\":\"t-draft\",\"content\":{\"title\":\"Draft\"}}").with(teacher()))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.published").value(false));
        mvc.perform(json(post("/api/admin/lessons"), "{\"chapterId\":" + chapter + ",\"slug\":\"t-draft\",\"content\":{\"title\":\"Again\"}}").with(teacher()))
            .andExpect(status().isConflict());

        mvc.perform(get("/api/course").with(student("s0"))).andExpect(jsonPath("$.chapters[0].lessons", not(hasItem("t-draft"))));
        mvc.perform(get("/api/course?preview=true").with(student("s0"))).andExpect(jsonPath("$.chapters[0].lessons", not(hasItem("t-draft"))));
        mvc.perform(get("/api/course?preview=true").with(teacher())).andExpect(jsonPath("$.chapters[0].lessons", hasItem("t-draft")));
        mvc.perform(json(put("/api/progress/lessons/t-draft"), "{\"seen\":true}").with(student("s0"))).andExpect(status().isNotFound());

        // Neither a scene nor a video yet: it can't be published
        mvc.perform(json(put("/api/admin/lessons/t-draft/published"), "{\"published\":true}").with(teacher()))
            .andExpect(status().isBadRequest());
    }

    @Test
    void anUploadedVideoIsProcessedAndServed() throws Exception {
        long chapter = firstChapter();
        mvc.perform(json(post("/api/admin/lessons"), "{\"chapterId\":" + chapter + ",\"slug\":\"t-video\",\"content\":{\"title\":\"Video lesson\"}}").with(teacher()))
            .andExpect(status().isCreated());
        byte[] bytes = new byte[5000];
        mvc.perform(multipart("/api/admin/lessons/t-video/video").file(new MockMultipartFile("file", "clip.mp4", "video/mp4", bytes)).with(teacher()))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.videoStatus").value("PROCESSING"));
        mvc.perform(multipart("/api/admin/lessons/t-video/video").file(new MockMultipartFile("file", "notes.txt", "text/plain", bytes)).with(teacher()))
            .andExpect(status().isBadRequest());

        worker.poll();

        String body = mvc.perform(get("/api/admin/lessons/t-video").with(teacher()))
            .andExpect(jsonPath("$.videoStatus").value("READY"))
            .andExpect(jsonPath("$.problems").isEmpty())
            .andReturn().getResponse().getContentAsString();
        String video = JsonPath.read(body, "$.video");
        assertThat(Files.size(props.published().resolve(Path.of(video).getFileName()))).isEqualTo(5000);
        mvc.perform(get(video).header("Range", "bytes=0-99")).andExpect(status().isPartialContent());

        mvc.perform(json(put("/api/admin/lessons/t-video/published"), "{\"published\":true}").with(teacher())).andExpect(status().isOk());
        mvc.perform(get("/api/course").with(student("s0"))).andExpect(jsonPath("$.lessons['t-video'].video").value(video));
    }

    @Test
    void aNewerUploadReplacesAQueuedOne() throws Exception {
        long chapter = firstChapter();
        mvc.perform(json(post("/api/admin/lessons"), "{\"chapterId\":" + chapter + ",\"slug\":\"t-twice\",\"content\":{\"title\":\"Twice\"}}").with(teacher()));
        mvc.perform(multipart("/api/admin/lessons/t-twice/video").file(new MockMultipartFile("file", "a.mp4", "video/mp4", new byte[10])).with(teacher()));
        mvc.perform(multipart("/api/admin/lessons/t-twice/video").file(new MockMultipartFile("file", "b.mp4", "video/mp4", new byte[20])).with(teacher()));
        worker.poll();
        String body = mvc.perform(get("/api/admin/lessons/t-twice").with(teacher())).andReturn().getResponse().getContentAsString();
        String video = JsonPath.read(body, "$.video");
        assertThat(Files.size(props.published().resolve(Path.of(video).getFileName()))).isEqualTo(20);
    }
}
