package cl.duoc.bff.config;

import java.util.HashMap;
import java.util.Map;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;

import lombok.extern.slf4j.Slf4j;

/**
 * Configuracion de RabbitMQ (mismo estilo que el taller 3 del profe).
 *
 *   exchange.compras --(compra.procesar)--> cola.compras        (compras pendientes)
 *   exchange.dlx     --(error.compra)-----> cola.compras.dlq    (compras con error)
 *
 * cola.compras tiene x-dead-letter-exchange: cuando el consumidor rechaza un mensaje
 * (basicNack sin reencolar), RabbitMQ lo mueve solo a cola.compras.dlq.
 */
@Slf4j
@Configuration
public class RabbitMQConfig {

    // Exchanges
    @Value("${rabbitmq.exchange.compras}")
    private String exchangeCompras;

    @Value("${rabbitmq.exchange.dlx}")
    private String exchangeDlx;

    // Queues
    @Value("${rabbitmq.queue.compras}")
    private String queueCompras;

    @Value("${rabbitmq.queue.compras.dlq}")
    private String queueComprasDlq;

    // Routing Keys
    @Value("${rabbitmq.routing.compra.procesar}")
    private String routingCompraProcesar;

    @Value("${rabbitmq.routing.error.compra}")
    private String routingErrorCompra;

    // ==================== EXCHANGES ====================

    @Bean
    DirectExchange exchangeCompras() {
        return new DirectExchange(exchangeCompras);
    }

    @Bean
    DirectExchange exchangeDlx() {
        return new DirectExchange(exchangeDlx);
    }

    // ==================== QUEUES ====================

    /** Cola principal: si un mensaje se rechaza, va al exchange.dlx con la routing key error.compra. */
    @Bean
    Queue queueCompras() {
        Map<String, Object> args = new HashMap<>();
        args.put("x-dead-letter-exchange", exchangeDlx);
        args.put("x-dead-letter-routing-key", routingErrorCompra);
        return new Queue(queueCompras, true, false, false, args);
    }

    /** Dead Letter Queue: guarda las compras que no se pudieron procesar. */
    @Bean
    Queue queueComprasDlq() {
        return new Queue(queueComprasDlq, true);
    }

    // ==================== BINDINGS ====================

    @Bean
    Binding bindingCompras() {
        return BindingBuilder.bind(queueCompras()).to(exchangeCompras()).with(routingCompraProcesar);
    }

    @Bean
    Binding bindingComprasDlq() {
        return BindingBuilder.bind(queueComprasDlq()).to(exchangeDlx()).with(routingErrorCompra);
    }

    // ==================== MESSAGE CONVERTER ====================

    /** Los mensajes viajan en formato JSON. */
    @Bean
    MessageConverter jsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory) {
        RabbitTemplate rabbitTemplate = new RabbitTemplate(connectionFactory);
        rabbitTemplate.setMessageConverter(jsonMessageConverter());
        return rabbitTemplate;
    }

    // ==================== RABBIT ADMIN ====================

    @Bean
    RabbitAdmin rabbitAdmin(ConnectionFactory connectionFactory) {
        RabbitAdmin admin = new RabbitAdmin(connectionFactory);
        admin.setAutoStartup(true);
        return admin;
    }

    // ==================== INICIALIZACION ====================

    /** Al arrancar, crea en RabbitMQ los exchanges, colas y bindings (si no existen). */
    @EventListener(ApplicationReadyEvent.class)
    public void declareRabbitMQComponents(ApplicationReadyEvent event) {
        log.info("=== DECLARANDO COMPONENTES RABBITMQ ===");
        try {
            RabbitAdmin rabbitAdmin = event.getApplicationContext().getBean(RabbitAdmin.class);
            rabbitAdmin.declareExchange(exchangeCompras());
            rabbitAdmin.declareExchange(exchangeDlx());
            rabbitAdmin.declareQueue(queueCompras());
            rabbitAdmin.declareQueue(queueComprasDlq());
            rabbitAdmin.declareBinding(bindingCompras());
            rabbitAdmin.declareBinding(bindingComprasDlq());
            log.info("=== COMPONENTES RABBITMQ DECLARADOS EXITOSAMENTE ===");
        } catch (Exception e) {
            log.error("ERROR AL DECLARAR COMPONENTES RABBITMQ: {}", e.getMessage());
        }
    }
}
