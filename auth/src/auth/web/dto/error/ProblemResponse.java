package auth.web.dto.error;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "Problem", requiredProperties = {"type", "title", "status", "timestamp"})
public class ProblemResponse {

    @Schema(format = "uri-reference")
    private String type;
    private String title;
    private int status;
    private String detail;
    @Schema(format = "uri-reference")
    private String instance;
    private Instant timestamp;
}
