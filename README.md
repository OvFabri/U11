# Unidad 11 — Contratos públicos e integración HTTP

## Qué incluye

- `codigo/U11-inicio`: proyecto de inicio completado con cliente de calendario, OpenAPI y reto de idempotencia.
- `evidencia/pruebas-completas.txt`: suite completa; 18 pruebas, 0 fallidas, 0 errores y 0 omitidas.
- `evidencia/openapi-http.txt`: comprobación con la aplicación iniciada; `GET /openapi.yaml` respondió 200.

## Cliente de calendario

La configuración `calendario.base-url` toma su valor de `CALENDARIO_URL` y usa `https://calendario.example` como referencia. `CalendarioConfig` crea un cliente con límites separados para conectar y leer. `CalendarioClientTest` sustituye el transporte: verifica la conversión de JSON a `Periodo` y que un 503 se propague como error HTTP. No contacta un calendario real.

## Idempotencia al crear alumnos

La tabla `solicitudes_idempotentes_alumno` tiene una clave primaria compuesta por la cuenta autenticada y `Idempotency-Key`, además de la huella SHA-256 del contenido normalizado y la respuesta original (`201`, JSON y `Location`). La cuenta forma parte del alcance para que una clave de otro usuario no reproduzca datos.

Una transacción inserta o reclama la clave, crea el alumno y guarda la respuesta. PostgreSQL coordina solicitudes simultáneas mediante la restricción única: una segunda solicitud espera a que se confirme la primera. Con la misma huella repite el mismo 201, cabecera `Location` y cuerpo; con la misma clave y otro contenido responde 409. Si la transacción falla, se revierten tanto el alumno como la clave. No hay un estado singleton en memoria.

La prueba `IdempotenciaAlumnoPostgresTest` usa Testcontainers y solicitudes HTTP simuladas con autenticación y CSRF reales. Comprueba dos solicitudes simultáneas con igual clave y contenido, una sola fila de alumno, una repetición con contenido diferente que responde 409 y el acceso público al OpenAPI. La versión de práctica conserva las respuestas idempotentes sin una limpieza automática; un servicio real debe definir cuánto tiempo retenerlas y cómo limpiar registros vencidos.

## Repetir las pruebas

Se necesita Java 21 o posterior y una API compatible con Docker para Testcontainers. Desde `codigo/U11-inicio`:

```bash
./mvnw -B -Dtest=CalendarioClientTest test
./mvnw -B -Dtest=IdempotenciaAlumnoPostgresTest test
./mvnw -B test
```

`requests.http` muestra cómo obtener el CSRF, conservar la sesión y crear un alumno con `Idempotency-Key`. Al reintentar, conserva la misma clave y el mismo contenido; cambiar el contenido con esa clave produce 409. El contrato completo está en `src/main/resources/static/openapi.yaml` y se sirve en `/openapi.yaml` (no incluye Swagger UI).

## Para Teams

Sube `U11-entrega.zip` a la tarea de la Unidad 11.
