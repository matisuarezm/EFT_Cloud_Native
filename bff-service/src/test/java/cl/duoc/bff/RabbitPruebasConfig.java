package cl.duoc.bff;

import org.mockito.Mockito;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;

/**
 * En las pruebas (pipeline) no hay RabbitMQ: RabbitTemplate y RabbitAdmin se reemplazan
 * por objetos simulados (Mockito).
 */
@Configuration
@Profile("test")
public class RabbitPruebasConfig {

    @Bean
    @Primary
    public RabbitTemplate rabbitTemplatePrueba() {
        return Mockito.mock(RabbitTemplate.class);
    }

    @Bean
    @Primary
    public RabbitAdmin rabbitAdminPrueba() {
        return Mockito.mock(RabbitAdmin.class);
    }
}
