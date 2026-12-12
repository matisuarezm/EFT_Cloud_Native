package cl.duoc.ventas.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configuracion de RabbitMQ. Spring (RabbitAdmin) crea estos elementos en RabbitMQ la primera vez
 * que se conecta, asi no hace falta crearlos a mano en la interfaz de administracion.
 *
 * Semana 7 - boletas:
 *   boletas.exchange --(boleta.nueva)--> boletas.queue
 *
 * Semana 8 - tickets (dos colas):
 *   COLA 1: tickets.exchange --(ticket.procesar)--> tickets.queue
 *           Recibe los datos de cada ticket (generado, subido a S3, modificado, eliminado).
 *           Tiene configurado un "dead letter exchange": si el consumidor RECHAZA un mensaje,
 *           RabbitMQ lo reenvia automaticamente a la cola 2.
 *   COLA 2: tickets.dlx --(ticket.error)--> tickets.error.queue
 *           Almacena TODOS los mensajes con error:
 *             - los tickets cuya operacion fallo (el productor los envia directo aqui), y
 *             - los mensajes que el consumidor no pudo guardar (llegan por dead-letter).
 */
@Configuration
public class RabbitMQConfig {

    // ---------------- Semana 7: boletas ----------------
    @Value("${app.rabbitmq.exchange}")
    private String exchange;

    @Value("${app.rabbitmq.queue}")
    private String cola;

    @Value("${app.rabbitmq.routing-key}")
    private String routingKey;

    // ---------------- Semana 8: tickets ----------------
    @Value("${app.rabbitmq.tickets.exchange}")
    private String ticketsExchange;

    @Value("${app.rabbitmq.tickets.queue}")
    private String ticketsCola;

    @Value("${app.rabbitmq.tickets.routing-key}")
    private String ticketsRoutingKey;

    @Value("${app.rabbitmq.tickets.dlx}")
    private String ticketsDlx;

    @Value("${app.rabbitmq.tickets.error-queue}")
    private String ticketsColaErrores;

    @Value("${app.rabbitmq.tickets.error-routing-key}")
    private String ticketsErrorRoutingKey;

    /** Cola durable: sobrevive a un reinicio de RabbitMQ (los mensajes persistentes no se pierden). */
    @Bean
    public Queue colaBoletas() {
        return QueueBuilder.durable(cola).build();
    }

    /** Exchange directo: entrega el mensaje a la cola cuya routing key coincide exactamente. */
    @Bean
    public DirectExchange exchangeBoletas() {
        return new DirectExchange(exchange, true, false);
    }

    /** Binding: los mensajes con routing key "boleta.nueva" van a boletas.queue. */
    @Bean
    public Binding bindingBoletas() {
        return BindingBuilder.bind(colaBoletas()).to(exchangeBoletas()).with(routingKey);
    }

    /**
     * COLA 1 (tickets.queue). Los argumentos x-dead-letter-* le indican a RabbitMQ a donde mandar
     * los mensajes rechazados: al exchange tickets.dlx con la routing key ticket.error (cola 2).
     */
    @Bean
    public Queue colaTickets() {
        return QueueBuilder.durable(ticketsCola)
                .withArgument("x-dead-letter-exchange", ticketsDlx)
                .withArgument("x-dead-letter-routing-key", ticketsErrorRoutingKey)
                .build();
    }

    @Bean
    public DirectExchange exchangeTickets() {
        return new DirectExchange(ticketsExchange, true, false);
    }

    @Bean
    public Binding bindingTickets() {
        return BindingBuilder.bind(colaTickets()).to(exchangeTickets()).with(ticketsRoutingKey);
    }

    /** COLA 2 (tickets.error.queue): guarda todos los mensajes con error. */
    @Bean
    public Queue colaTicketsErrores() {
        return QueueBuilder.durable(ticketsColaErrores).build();
    }

    /** Dead letter exchange: recibe los errores (del productor y los rechazados por el consumidor). */
    @Bean
    public DirectExchange exchangeTicketsErrores() {
        return new DirectExchange(ticketsDlx, true, false);
    }

    @Bean
    public Binding bindingTicketsErrores() {
        return BindingBuilder.bind(colaTicketsErrores()).to(exchangeTicketsErrores()).with(ticketsErrorRoutingKey);
    }

    /**
     * Convierte los mensajes (boletas y tickets) a JSON. Usa el ObjectMapper de Spring, que escribe
     * las fechas en formato ISO. Spring Boot aplica este conversor automaticamente al RabbitTemplate.
     */
    @Bean
    public MessageConverter conversorJson(ObjectMapper objectMapper) {
        return new Jackson2JsonMessageConverter(objectMapper);
    }
}
