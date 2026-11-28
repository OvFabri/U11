package mx.edu.backendacademico.exception;

public class ClaveIdempotenciaInvalidaException extends RuntimeException {
    public ClaveIdempotenciaInvalidaException() {
        super("La cabecera Idempotency-Key debe tener entre 1 y 200 caracteres no blancos");
    }
}
