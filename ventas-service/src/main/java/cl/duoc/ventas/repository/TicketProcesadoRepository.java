package cl.duoc.ventas.repository;

import cl.duoc.ventas.model.TicketProcesado;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/** Semana 8: acceso a la tabla TICKETS_PROCESADOS. */
public interface TicketProcesadoRepository extends JpaRepository<TicketProcesado, Long> {

    boolean existsByMensajeId(String mensajeId);

    List<TicketProcesado> findAllByOrderByFechaRegistroDesc();
}
