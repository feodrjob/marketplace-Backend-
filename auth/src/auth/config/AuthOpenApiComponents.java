package auth.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.SpecVersion;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import org.springdoc.core.customizers.OpenApiCustomizer;

import java.util.List;
import java.util.Set;

/** Сохраняет публичные имена типов клиента для общих полей и ответов, выведенных Springdoc из DTO. */
final class AuthOpenApiComponents implements OpenApiCustomizer {
    @Override
    public void customise(OpenAPI api) {
        Components components = api.getComponents();
        nameField(components, "Email", "email", "RegisterBuyerRequest", "RegisterSellerRequest", "LoginRequest", "UserProfile");
        nameField(components, "Password", "password", "LoginRequest");
        nameField(components, "RegistrationPassword", "password", "RegisterBuyerRequest", "RegisterSellerRequest");
        nameField(components, "Inn", "inn", "RegisterSellerRequest");
        components.getSchemas().get("Password").setPattern("\\S");
        nameField(components, "CompanyName", "companyName", "RegisterSellerRequest", "SellerShopResponse", "UpdateProfileRequest");
        nameField(components, "AccessToken", "accessToken", "AuthResponse", "AccessTokenResponse");
        components.getSchemas().get("AccessToken").setMinLength(1);
        nameField(components, "OptionalText", "fullName", "RegisterBuyerRequest", "UpdateProfileRequest", "UserProfile");
        nameField(components, "OptionalText", "phone", "RegisterBuyerRequest", "UpdateProfileRequest", "UserProfile");
        nameField(components, "OptionalText", "description", "RegisterSellerRequest", "UpdateProfileRequest", "UserProfile");
        nameField(components, "OptionalText", "department", "UserProfile");

        for (String name : List.of("RegisterBuyerRequest", "RegisterSellerRequest", "LoginRequest",
                "AuthResponse", "AccessTokenResponse", "SellerShopResponse", "UserProfile")) {
            components.getSchemas().get(name).setAdditionalProperties(false);
        }
        profilePatch(components);
        Schema<?> profile = components.getSchemas().get("UserProfile");
        profile.getProperties().get("inn").setTypes(null);
        profile.getProperties().get("inn").setAnyOf(List.of(ref("Inn"), new Schema<>(SpecVersion.V31).types(Set.of("null"))));
        profileRoles(profile);
        validationProblem(components.getSchemas().get("ValidationProblem"));
        api.getPaths().values().forEach(path -> path.readOperations().forEach(op -> nameResponses(components, op)));
    }

    private static void nameField(Components components, String alias, String field, String... models) {
        for (String name : models) {
            Schema<?> model = components.getSchemas().get(name);
            Schema<?> property = model.getProperties().put(field, ref(alias));
            components.getSchemas().putIfAbsent(alias, property);
        }
    }

    private static Schema<?> ref(String name) {
        return new Schema<>(SpecVersion.V31).$ref("#/components/schemas/" + name);
    }

    private static void profilePatch(Components components) {
        Schema<?> patch = components.getSchemas().get("UpdateProfileRequest");
        var fields = patch.getProperties();
        components.addSchemas("BuyerProfilePatch", new Schema<>(SpecVersion.V31).types(Set.of("object"))
                .additionalProperties(false).addProperty("fullName", fields.get("fullName")).addProperty("phone", fields.get("phone")));
        components.addSchemas("SellerProfilePatch", new Schema<>(SpecVersion.V31).types(Set.of("object"))
                .additionalProperties(false).addProperty("companyName", fields.get("companyName")).addProperty("description", fields.get("description")));
        patch.setProperties(null);
        patch.setTypes(null);
        // Пустой объект допустим в обеих ветках, а поля двух ролей вместе недопустимы.
        patch.setAnyOf(List.of(ref("BuyerProfilePatch"), ref("SellerProfilePatch")));
    }

    private static void profileRoles(Schema<?> profile) {
        var seller = new Schema<>(SpecVersion.V31);
        seller.setIf(new Schema<>(SpecVersion.V31).addProperty("role", new Schema<>(SpecVersion.V31).types(Set.of("string"))._const("SELLER")));
        seller.setThen(new Schema<>(SpecVersion.V31).required(List.of("companyName", "inn"))
                .addProperty("companyName", ref("CompanyName")).addProperty("inn", ref("Inn")));
        seller.setElse(nullFields("companyName", "inn", "description"));
        var buyer = new Schema<>(SpecVersion.V31);
        buyer.setIf(new Schema<>(SpecVersion.V31).addProperty("role", new Schema<>(SpecVersion.V31).types(Set.of("string"))._enum(List.of("SELLER", "ADMIN"))));
        buyer.setThen(nullFields("fullName", "phone"));
        var admin = new Schema<>(SpecVersion.V31);
        admin.setIf(new Schema<>(SpecVersion.V31).addProperty("role", new Schema<>(SpecVersion.V31).types(Set.of("string"))._enum(List.of("BUYER", "SELLER"))));
        admin.setThen(nullFields("department"));
        profile.setAllOf(List.of(seller, buyer, admin));
    }

    private static Schema<?> nullFields(String... names) {
        var result = new Schema<>(SpecVersion.V31);
        for (String name : names) result.addProperty(name, new Schema<>(SpecVersion.V31).types(Set.of("null")));
        return result;
    }

    private static void validationProblem(Schema<?> problem) {
        Schema<?> details = problem.getProperties().get("details");
        details.setMinProperties(1);
        problem.setProperties(null);
        problem.setRequired(null);
        problem.setAllOf(List.of(ref("Problem"), new Schema<>(SpecVersion.V31).types(Set.of("object"))
                .required(List.of("details"))
                .addProperty("type", new Schema<>(SpecVersion.V31).types(Set.of("string"))._const("ValidationError"))
                .addProperty("status", new Schema<>(SpecVersion.V31)._const(422))
                .addProperty("details", details)));
    }

    private static void nameResponses(Components components, Operation op) {
        switch (op.getOperationId()) {
            case "registerBuyer", "registerSeller", "login", "updateCurrentUser" ->
                    response(components, op, "400", "MalformedJson");
        }
        switch (op.getOperationId()) {
            case "registerBuyer" -> {
                response(components, op, "409", "EmailConflict");
                response(components, op, "422", "FieldValidation");
            }
            case "login" -> response(components, op, "422", "FieldValidation");
            case "logout" -> response(components, op, "401", "AccessUnauthorized");
            case "getCurrentUser", "updateCurrentUser" -> {
                response(components, op, "200", "CurrentProfile");
                response(components, op, "401", "AccessUnauthorized");
                if (op.getRequestBody() != null) op.getRequestBody().setRequired(true);
            }
        }
        op.getResponses().forEach((code, response) -> {
            if (response.getHeaders() != null && response.getHeaders().containsKey("Set-Cookie")) {
                String alias = code.equals("204") ? "ClearRefreshCookie" : "RefreshCookie";
                components.addHeaders(alias, response.getHeaders().put("Set-Cookie",
                        new Header().$ref("#/components/headers/" + alias)));
            }
        });
    }

    private static void response(Components components, Operation op, String status, String alias) {
        ApiResponse body = op.getResponses().put(status, new ApiResponse().$ref("#/components/responses/" + alias));
        if (alias.equals("AccessUnauthorized")) {
            body.addHeaderObject("WWW-Authenticate", new Header().schema(new Schema<>(SpecVersion.V31).types(Set.of("string")).example("Bearer")));
        }
        components.addResponses(alias, body);
    }
}
