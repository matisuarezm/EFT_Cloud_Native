package cl.duoc.ventas;

import org.mockito.Mockito;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;

/**
 * Semana 7: en el perfil "test" (pipeline de GitHub Actions) no hay un RabbitMQ real.
 * Se reemplazan RabbitTemplate y AmqpAdmin por objetos simulados (Mockito), asi las pruebas
 * existentes que crean compras no intentan conectarse a la cola.
 */
@Configuration
@Profile("test")
public class RabbitPruebasConfig {

    @Bean
    @Primary
    public RabbitTemplate rabbitTemplate() {
        return Mockito.mock(RabbitTemplate.class);
    }

    @Bean
    @Primary
    public AmqpAdmin amqpAdmin() {
        return Mockito.mock(AmqpAdmin.class);
    }
}
