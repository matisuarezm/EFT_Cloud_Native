-- ============================================================
-- EFT CDY2204 - Eventos de ejemplo
-- (eventos-service tambien los crea al arrancar si la tabla esta vacia: DatosIniciales.java)
-- ============================================================
INSERT INTO EVENTOS (NOMBRE, DESCRIPCION, LUGAR, FECHA_EVENTO, PRECIO_ENTRADA, CAPACIDAD, ENTRADAS_DISPONIBLES)
VALUES ('Concierto Rock en el Parque', 'Bandas nacionales en vivo', 'Parque O''Higgins, Santiago',
        TIMESTAMP '2027-03-20 20:00:00', 25000, 500, 500);

INSERT INTO EVENTOS (NOMBRE, DESCRIPCION, LUGAR, FECHA_EVENTO, PRECIO_ENTRADA, CAPACIDAD, ENTRADAS_DISPONIBLES)
VALUES ('Festival de Jazz Valparaiso', 'Tres escenarios y food trucks', 'Muelle Baron, Valparaiso',
        TIMESTAMP '2027-04-03 20:00:00', 18000, 300, 300);

INSERT INTO EVENTOS (NOMBRE, DESCRIPCION, LUGAR, FECHA_EVENTO, PRECIO_ENTRADA, CAPACIDAD, ENTRADAS_DISPONIBLES)
VALUES ('Stand-up Comedy Night', 'Show de comedia para mayores de 18', 'Teatro Caupolican, Santiago',
        TIMESTAMP '2027-04-10 21:00:00', 12000, 150, 150);

COMMIT;
