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
 * Semana 7: configuracion de RabbitMQ (cola de mensajes asincronos).
 *
 * Se definen los tres elementos clave de RabbitMQ:
 *   - Exchange (tipo direct): recibe las boletas que envia el productor.
 *   - Cola (durable): guarda las boletas hasta que el consumidor las procese.
 *   - Binding: une el exchange con la cola usando una clave de enrutamiento (routing key).
 *
 *   productor --(routing key "boleta.nueva")--> boletas.exchange --binding--> boletas.queue --> consumidor
 *
 * Spring (RabbitAdmin) crea estos elementos automaticamente en RabbitMQ la primera vez que se
 * conecta, asi no hace falta crearlos a mano en la interfaz de administracion.
 * Los nombres se leen de application.properties.
 */
@Configuration
public class RabbitMQConfig {

    @Value("${app.rabbitmq.exchange}")
    private String exchange;

    @Value("${app.rabbitmq.queue}")
    private String cola;

    @Value("${app.rabbitmq.routing-key}")
    private String routingKey;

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
    public Binding bindingBoletas(Queue colaBoletas, DirectExchange exchangeBoletas) {
        return BindingBuilder.bind(colaBoletas).to(exchangeBoletas).with(routingKey);
    }

    /**
     * Convierte la boleta (objeto Java) a JSON al enviarla. Usa el ObjectMapper de Spring,
     * que escribe las fechas en formato ISO (2026-12-05T10:30:00) en vez de numeros.
     * Spring Boot aplica este conversor automaticamente al RabbitTemplate.
     */
    @Bean
    public MessageConverter conversorJson(ObjectMapper objectMapper) {
        return new Jackson2JsonMessageConverter(objectMapper);
    }
}
