-- ============================================================
-- EFT CDY2204 - Consultas para revisar el funcionamiento (video / informe)
-- ============================================================

-- Eventos y entradas disponibles
SELECT ID, NOMBRE, FECHA_EVENTO, PRECIO_ENTRADA, ENTRADAS_DISPONIBLES FROM EVENTOS ORDER BY ID;

-- Ultimas compras (las del BFF llegan por cola.compras)
SELECT ID, NOMBRE_EVENTO, NOMBRE_CLIENTE, CANTIDAD_ENTRADAS, PRECIO_UNITARIO, PRECIO_TOTAL, FECHA_COMPRA
FROM COMPRAS ORDER BY ID DESC FETCH FIRST 10 ROWS ONLY;

-- Tickets generados y su estado (GENERADO_EFS -> SUBIDO_S3)
SELECT ID, CODIGO, COMPRA_ID, ESTADO, RUTA_ARCHIVO FROM TICKETS ORDER BY ID DESC FETCH FIRST 10 ROWS ONLY;

-- Boletas (Semana 7) y operaciones de tickets procesadas desde la cola (Semana 8)
SELECT * FROM BOLETAS ORDER BY ID DESC FETCH FIRST 10 ROWS ONLY;
SELECT * FROM TICKETS_PROCESADOS ORDER BY FECHA_REGISTRO DESC FETCH FIRST 10 ROWS ONLY;
