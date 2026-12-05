package cl.duoc.ventas.repository;

import cl.duoc.ventas.model.Boleta;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/** Semana 7: acceso a la tabla BOLETAS. */
public interface BoletaRepository extends JpaRepository<Boleta, Long> {

    boolean existsByCompraId(Long compraId);

    List<Boleta> findAllByOrderByFechaRegistroDesc();
}
