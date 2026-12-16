package auth.web.dto.user;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "BUYER меняет fullName и phone, SELLER — companyName и description. " +
        "Пропущенные поля сохраняются. Имя, телефон и описание можно очистить через null.")
public class UpdateProfileRequest {

    @Schema(types = {"string", "null"})
    private String fullName;
    @JsonIgnore
    private boolean fullNameSpecified;

    @Schema(types = {"string", "null"})
    private String phone;
    @JsonIgnore
    private boolean phoneSpecified;

    private String companyName;
    @JsonIgnore
    private boolean companyNameSpecified;

    @Schema(types = {"string", "null"})
    private String description;
    @JsonIgnore
    private boolean descriptionSpecified;

    @Schema(hidden = true)
    private String inn;
    @JsonIgnore
    private boolean innSpecified;

    @JsonProperty("fullName")
    public void setFullName(String fullName) {
        this.fullName = fullName;
        this.fullNameSpecified = true;
    }

    @JsonProperty("phone")
    public void setPhone(String phone) {
        this.phone = phone;
        this.phoneSpecified = true;
    }

    @JsonProperty("companyName")
    public void setCompanyName(String companyName) {
        this.companyName = companyName;
        this.companyNameSpecified = true;
    }

    @JsonProperty("description")
    public void setDescription(String description) {
        this.description = description;
        this.descriptionSpecified = true;
    }

    @JsonProperty("inn")
    public void setInn(String inn) {
        this.inn = inn;
        this.innSpecified = true;
    }
}
