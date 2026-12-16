package auth.web.dto.error;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.Map;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "ValidationProblem", requiredProperties = {"type", "title", "status", "timestamp", "details"})
public class ValidationProblemResponse {

    private String type;
    private String title;
    private int status;
    private Map<String, String> details;
    private String instance;
    private Instant timestamp;
}
