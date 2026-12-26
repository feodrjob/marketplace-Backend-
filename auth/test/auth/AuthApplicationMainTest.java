package auth;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

class AuthApplicationMainTest {

    @Test
    @DisplayName("main доходит до Spring и останавливается без базы")
    void mainStopsWhenDatabaseIsUnreachable() {
        assertThrows(Throwable.class, () -> AuthApplication.main(new String[]{
                "--server.port=0",
                "--spring.main.banner-mode=off",
                "--spring.datasource.url=jdbc:postgresql://127.0.0.1:1/none?connectTimeout=1",
                "--spring.datasource.username=none",
                "--spring.datasource.password=none",
                "--spring.datasource.hikari.connection-timeout=250",
                "--spring.datasource.hikari.initialization-fail-timeout=1"
        }));
    }
}
