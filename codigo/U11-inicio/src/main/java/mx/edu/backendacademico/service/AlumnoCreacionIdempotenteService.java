package mx.edu.backendacademico.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import mx.edu.backendacademico.domain.Alumno;
import mx.edu.backendacademico.domain.EstatusAlumno;
import mx.edu.backendacademico.dto.AlumnoMapper;
import mx.edu.backendacademico.dto.AlumnoResponse;
import mx.edu.backendacademico.exception.ClaveIdempotenciaInvalidaException;
import mx.edu.backendacademico.exception.ClaveIdempotenciaReutilizadaException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
public class AlumnoCreacionIdempotenteService {
    private final JdbcTemplate jdbc;
    private final AlumnoService alumnos;
    private final ObjectMapper json;

    public AlumnoCreacionIdempotenteService(JdbcTemplate jdbc, AlumnoService alumnos, ObjectMapper json) {
        this.jdbc = jdbc;
        this.alumnos = alumnos;
        this.json = json;
    }

    @Transactional
    public Resultado crear(String solicitante, String clave, String matricula, String nombre, String correo) {
        if (clave == null || clave.isBlank() || clave.length() > 200) {
            throw new ClaveIdempotenciaInvalidaException();
        }

        // Huella del contenido normalizado; el solicitante separa claves de cuentas distintas.
        var contenido = new Alumno(null, matricula, nombre, correo, EstatusAlumno.ACTIVO);
        String huella = huella(contenido);
        int reclamada = jdbc.update("""
            INSERT INTO solicitudes_idempotentes_alumno(solicitante, clave, huella)
            VALUES (?, ?, ?)
            ON CONFLICT (solicitante, clave) DO NOTHING
            """, solicitante, clave, huella);

        if (reclamada == 1) {
            // La creación del alumno y el registro de respuesta confirman o revierten juntos.
            var creado = alumnos.crear(contenido.matricula(), contenido.nombre(), contenido.correo());
            AlumnoResponse respuesta = AlumnoMapper.toResponse(creado);
            String body = serializar(respuesta);
            String location = "/api/v1/alumnos/" + creado.id();
            int guardadas = jdbc.update("""
                UPDATE solicitudes_idempotentes_alumno
                SET estado_http = 201, respuesta_json = ?, location = ?
                WHERE solicitante = ? AND clave = ?
                """, body, location, solicitante, clave);
            if (guardadas != 1) throw new IllegalStateException("No se pudo guardar la respuesta idempotente");
            return new Resultado(respuesta, location, false);
        }

        var anterior = jdbc.queryForObject("""
            SELECT huella, estado_http, respuesta_json, location
            FROM solicitudes_idempotentes_alumno
            WHERE solicitante = ? AND clave = ?
            """, (rs, row) -> new RespuestaGuardada(
                rs.getString("huella"), rs.getObject("estado_http", Integer.class),
                rs.getString("respuesta_json"), rs.getString("location")), solicitante, clave);
        if (!MessageDigest.isEqual(huella.getBytes(StandardCharsets.US_ASCII),
                                   anterior.huella().getBytes(StandardCharsets.US_ASCII))) {
            throw new ClaveIdempotenciaReutilizadaException();
        }
        // Una fila sin respuesta no puede confirmarse: ambas escrituras pertenecen a esta transacción.
        if (anterior.estadoHttp() == null || anterior.respuestaJson() == null || anterior.location() == null) {
            throw new IllegalStateException("La solicitud idempotente no tiene una respuesta confirmada");
        }
        return new Resultado(deserializar(anterior.respuestaJson()), anterior.location(), true);
    }

    private String huella(Alumno alumno) {
        String canonico = segmento(alumno.matricula()) + segmento(alumno.nombre()) + segmento(alumno.correo());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(canonico.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException imposible) {
            throw new IllegalStateException("SHA-256 no está disponible", imposible);
        }
    }

    private String segmento(String valor) {
        return valor.length() + ":" + valor;
    }

    private String serializar(AlumnoResponse respuesta) {
        try {
            return json.writeValueAsString(respuesta);
        } catch (JacksonException ex) {
            throw new IllegalStateException("No se pudo guardar la respuesta de creación", ex);
        }
    }

    private AlumnoResponse deserializar(String respuesta) {
        try {
            return json.readValue(respuesta, AlumnoResponse.class);
        } catch (JacksonException ex) {
            throw new IllegalStateException("No se pudo recuperar la respuesta guardada", ex);
        }
    }

    public record Resultado(AlumnoResponse alumno, String location, boolean repetida) { }
    private record RespuestaGuardada(String huella, Integer estadoHttp, String respuestaJson, String location) { }
}
