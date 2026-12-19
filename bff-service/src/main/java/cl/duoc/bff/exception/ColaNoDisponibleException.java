package cl.duoc.bff.exception;

/** No se pudo publicar el mensaje en RabbitMQ (503). */
public class ColaNoDisponibleException extends RuntimeException {

    public ColaNoDisponibleException(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }
}
