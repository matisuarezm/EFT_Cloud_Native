package cl.duoc.bff;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * EFT - BFF (Backend for Frontend).
 *
 * Es la puerta de entrada para el cliente (Postman, a traves del API Gateway). Orquesta:
 *   - Consultar eventos            -> los pide a eventos-service.
 *   - Comprar (PRODUCE)            -> publica la compra en la cola "cola.compras" (RabbitMQ).
 *   - Procesar compras (CONSUME)   -> lee la cola y llama a ventas-service para registrar la compra
 *                                     y generar los tickets (Oracle + EFS + S3 + colas de tickets).
 *   - Si una compra falla          -> se rechaza y RabbitMQ la deja en "cola.compras.dlq".
 */
@SpringBootApplication
public class BffServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(BffServiceApplication.class, args);
    }
}
