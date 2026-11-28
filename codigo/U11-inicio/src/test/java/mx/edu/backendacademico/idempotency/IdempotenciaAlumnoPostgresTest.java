package mx.edu.backendacademico.idempotency;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class IdempotenciaAlumnoPostgresTest {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void documentoOpenApiSeSirveComoRecursoPublico() throws Exception {
        mvc.perform(get("/openapi.yaml"))
            .andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.containsString("openapi: 3.1.0")));
    }

    @Test
    void dosSolicitudesSimultaneasConLaMismaClaveCreanUnSoloAlumnoYRepiten201() throws Exception {
        String sufijo = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String clave = "idem-" + UUID.randomUUID();
        String matricula = "I" + sufijo;
        String body = "{\"matricula\":\"" + matricula + "\",\"nombre\":\"Ada Lovelace\",\"correo\":\"ada" + sufijo + "@u.mx\"}";
        var listas = new CountDownLatch(2);
        var iniciar = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var primera = pool.submit(() -> enviarCuandoInicie(listas, iniciar, clave, body));
            var segunda = pool.submit(() -> enviarCuandoInicie(listas, iniciar, clave, body));
            assertTrue(listas.await(10, TimeUnit.SECONDS), "Las dos solicitudes deben estar listas");
            iniciar.countDown();
            MvcResult r1 = primera.get(30, TimeUnit.SECONDS);
            MvcResult r2 = segunda.get(30, TimeUnit.SECONDS);

            assertEquals(201, r1.getResponse().getStatus());
            assertEquals(201, r2.getResponse().getStatus());
            assertEquals(r1.getResponse().getHeader("Location"), r2.getResponse().getHeader("Location"));
            assertEquals(r1.getResponse().getContentAsString(), r2.getResponse().getContentAsString());
            assertEquals(1, cantidad("SELECT COUNT(*) FROM alumnos WHERE matricula = ?", matricula));
            assertEquals(1, cantidad("SELECT COUNT(*) FROM solicitudes_idempotentes_alumno WHERE solicitante = ? AND clave = ?", "docente", clave));
        } finally {
            iniciar.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void laMismaClaveConOtroContenidoDevuelve409YNoCreaOtroAlumno() throws Exception {
        String sufijo = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String clave = "idem-" + UUID.randomUUID();
        String matricula = "D" + sufijo;
        String bodyInicial = "{\"matricula\":\"" + matricula + "\",\"nombre\":\"Ada Lovelace\",\"correo\":\"ada" + sufijo + "@u.mx\"}";
        String bodyDistinto = "{\"matricula\":\"" + matricula + "\",\"nombre\":\"Grace Hopper\",\"correo\":\"grace" + sufijo + "@u.mx\"}";

        MvcResult creado = enviar(clave, bodyInicial);
        MvcResult conflicto = enviar(clave, bodyDistinto);

        assertEquals(201, creado.getResponse().getStatus());
        assertEquals(409, conflicto.getResponse().getStatus());
        assertTrue(conflicto.getResponse().getContentAsString().contains("CLAVE_IDEMPOTENCIA_REUTILIZADA"));
        assertEquals(1, cantidad("SELECT COUNT(*) FROM alumnos WHERE matricula = ?", matricula));
    }

    private MvcResult enviarCuandoInicie(CountDownLatch listas, CountDownLatch iniciar,
                                          String clave, String body) throws Exception {
        listas.countDown();
        if (!iniciar.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("No se liberó la barrera");
        return enviar(clave, body);
    }

    private MvcResult enviar(String clave, String body) throws Exception {
        return mvc.perform(post("/api/v1/alumnos")
                .with(httpBasic("docente", "docente123"))
                .with(csrf())
                .header("Idempotency-Key", clave)
                .contentType("application/json")
                .content(body))
            .andReturn();
    }

    private int cantidad(String sql, Object... parametros) {
        return jdbc.queryForObject(sql, Integer.class, parametros);
    }
}
