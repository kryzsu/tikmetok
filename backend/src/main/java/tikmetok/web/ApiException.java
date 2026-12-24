package tikmetok.web;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** An error the pages can show as it is: {"errors": ["…"]}. */
public class ApiException extends RuntimeException {

    final HttpStatus status;
    final List<String> errors;

    public ApiException(HttpStatus status, List<String> errors) {
        super(String.join("; ", errors));
        this.status = status;
        this.errors = errors;
    }

    public static ApiException badRequest(List<String> errors) { return new ApiException(HttpStatus.BAD_REQUEST, errors); }
    public static ApiException badRequest(String error) { return badRequest(List.of(error)); }
    public static ApiException notFound(String what) { return new ApiException(HttpStatus.NOT_FOUND, List.of("No such " + what + ".")); }
    public static ApiException conflict(String error) { return new ApiException(HttpStatus.CONFLICT, List.of(error)); }

    @RestControllerAdvice
    static class Handler {
        @ExceptionHandler(ApiException.class)
        ResponseEntity<Map<String, List<String>>> handle(ApiException e) {
            return ResponseEntity.status(e.status).body(Map.of("errors", e.errors));
        }
    }
}
