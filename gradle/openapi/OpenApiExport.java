import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import tools.jackson.dataformat.yaml.YAMLMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Runs only in the Gradle openApi source set, outside the shipped services. */
public final class OpenApiExport {
    public static void main(String[] args) throws Exception {
        Class<?> application = Class.forName(args[0]);
        export(application, Path.of(args[1]), false);
        if (args.length == 3) export(application, Path.of(args[2]), true);
    }

    private static void export(Class<?> application, Path output, boolean internal) throws Exception {
        var options = new ArrayList<>(List.of(
                "--server.address=127.0.0.1", "--server.port=0",
                "--spring.config.location=classpath:/application.yml",
                "--spring.profiles.active=openapi-export",
                "--spring.datasource.url=jdbc:h2:mem:openapi",
                "--spring.datasource.driver-class-name=org.h2.Driver",
                "--spring.datasource.username=sa", "--spring.datasource.password=",
                "--spring.flyway.enabled=false", "--spring.sql.init.mode=never",
                "--spring.jpa.hibernate.ddl-auto=none",
                "--catalog.search.initialize-on-startup=false", "--catalog.search.sync-enabled=false",
                "--media.storage.initialize-bucket=false",
                "--spring.main.banner-mode=off", "--logging.level.root=ERROR"));
        if (internal) options.add("--springdoc.paths-to-match=/internal/**");

        try (var context = SpringApplication.run(application, options.toArray(String[]::new));
             var client = HttpClient.newHttpClient()) {
            if (internal) {
                var api = context.getBean(OpenAPI.class);
                api.getInfo().title(api.getInfo().getTitle() + " — Internal")
                        .description("Межсервисный контракт. Доступ только с токеном соответствующей пары сервисов.");
                api.getComponents().setSecuritySchemes(Map.of("internalToken", new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.HEADER).name("X-Internal-Token")));
            }
            int port = ((WebServerApplicationContext) context).getWebServer().getPort();
            var uri = URI.create("http://127.0.0.1:" + port + "/v3/api-docs.yaml");
            var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(60)).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new IOException(application.getName() + ": " + uri + " returned HTTP " + response.statusCode());
            }
            var yaml = new YAMLMapper().readTree(response.body());
            var paths = yaml.path("paths");
            String prefix = internal ? "/internal/" : "/api/v1/";
            if (!yaml.path("openapi").asString("").startsWith("3.1.") || !paths.isObject() || paths.isEmpty()
                    || paths.propertyNames().stream().anyMatch(path -> !path.startsWith(prefix))) {
                throw new IOException("Invalid OpenAPI response or unexpected paths for " + output);
            }
            Files.createDirectories(output.getParent());
            Files.write(output, response.body());
        }
    }
}
