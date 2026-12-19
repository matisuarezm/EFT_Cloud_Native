package cl.duoc.bff.dto;

import com.fasterxml.jackson.databind.JsonNode;

/** Mensaje que esta en la DLQ y el motivo que dejo RabbitMQ en el header x-death. */
public record MensajeDlqResponse(String motivo, JsonNode contenido) {
}
