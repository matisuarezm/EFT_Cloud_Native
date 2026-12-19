# Eventos Cloud Native – Semanas 1 a 8 + EFT (CDY2204)

## Cinthya Guzman / Matias Suarez

Sistema de **registro de eventos y venta de entradas**, construido con dos microservicios Spring Boot,
persistencia en **Oracle Cloud (Autonomous Database)** y despliegue continuo con
**GitHub Actions → Docker Hub → AWS EC2**.

## Arquitectura

```
                 push a main
 Desarrollador ───────────────► GitHub Actions
                                  │ 1. test   (mvn verify, H2 en memoria)
                                  │ 2. docker (build + push a Docker Hub)
                                  │ 3. deploy (SSH a EC2: docker compose pull/up)
                                  ▼
                       ┌──────────────── EC2 (Docker) ────────────────┐
 Postman ──:8081──────►│ eventos-service  ◄──── REST ────  ventas-service │◄──:8082── Postman
                       └────────┬───────────────────────────────┬─────┘
                                │            JDBC (TLS)          │
                                ▼                                ▼
                        Oracle Autonomous Database (tablas EVENTOS y COMPRAS)
```

| Microservicio     | Puerto | Responsabilidad                                         |
|-------------------|--------|---------------------------------------------------------|
| `eventos-service` | 8081   | Listar y crear eventos, controlar entradas disponibles  |
| `ventas-service`  | 8082   | Comprar entradas y guardar el resumen de cada compra    |

`ventas-service` llama a `eventos-service` para descontar las entradas (con un `UPDATE` atómico,
así nunca se venden más entradas que la capacidad) y obtener el precio vigente.

## Cómo se cumple cada requisito

| Requisito del caso | Implementación |
|---|---|
| Endpoint que lista eventos disponibles con nombre, fecha y precio | `GET /api/eventos` |
| Endpoint para agregar eventos, persistido en Oracle Cloud | `POST /api/eventos` → tabla `EVENTOS` |
| Endpoint de compra con resumen (evento, nº entradas, precio unitario y total) guardado en Oracle | `POST /api/compras` → tabla `COMPRAS` |
| Despliegue automático al hacer push a `main`, imagen en Docker Hub y despliegue en EC2 | `.github/workflows/ci-cd.yml` + `compose.yml` |

## Endpoints

### eventos-service (`http://<host>:8081`)

| Método | Ruta | Descripción |
|---|---|---|
| GET  | `/api/eventos` | Eventos disponibles (fecha futura y con entradas) |
| GET  | `/api/eventos?todos=true` | Todos los eventos |
| GET  | `/api/eventos/{id}` | Detalle de un evento |
| POST | `/api/eventos` | Crear evento |
| POST | `/api/eventos/{id}/reservas` | Descuenta entradas (uso interno de ventas-service) |
| GET  | `/actuator/health` | Estado del servicio |

**Crear evento**

```json
POST /api/eventos
{
  "nombre": "Lollapalooza Chile 2027",
  "descripcion": "Festival de musica - dia 1",
  "lugar": "Parque Cerrillos, Santiago",
  "fecha": "2027-03-20T14:00:00",
  "precioEntrada": 95000,
  "capacidad": 1000
}
```

### ventas-service (`http://<host>:8082`)

| Método | Ruta | Descripción |
|---|---|---|
| POST | `/api/compras` | Comprar entradas |
| GET  | `/api/compras` | Listar compras |
| GET  | `/api/compras/{id}` | Detalle de una compra |
| GET  | `/actuator/health` | Estado del servicio |

**Comprar entradas**

```json
POST /api/compras
{
  "eventoId": 1,
  "cantidad": 3,
  "nombreCliente": "Camila Rojas",
  "emailCliente": "camila.rojas@correo.cl"
}
```

Respuesta `201 Created`:

```json
{
  "idCompra": 1,
  "eventoId": 1,
  "evento": "Lollapalooza Chile 2027",
  "fechaEvento": "2027-03-20T14:00:00",
  "nombreCliente": "Camila Rojas",
  "emailCliente": "camila.rojas@correo.cl",
  "cantidadEntradas": 3,
  "precioUnitario": 95000,
  "precioTotal": 285000,
  "fechaCompra": "2026-10-23T18:30:12.512"
}
```

### Errores

| Código | Cuándo |
|---|---|
| 400 | Datos inválidos (campos vacíos, fecha pasada, cantidad < 1 o > 10, email inválido) |
| 404 | El evento o la compra no existen |
| 409 | No quedan entradas suficientes o el evento ya se realizó |
| 503 | ventas-service no logra comunicarse con eventos-service |

---

## EFT – BFF que orquesta la cola de compras

Siguiendo la recomendación del docente ("mantener la arquitectura desarrollada"), la EFT reutiliza todo el sistema de las Semanas 1 a 8 y agrega un tercer microservicio, **`bff-service`** (Backend for Frontend, puerto 8083), cuya función es orquestar las llamadas a las colas. Además se agregan **pruebas de integración con un RabbitMQ real** (Testcontainers) y los **scripts de la base Oracle** (`scripts-oracle/`).

```
Postman ──Bearer JWT (Azure AD B2C)──► API Gateway (autorizador JWT) ── 401 sin token
                                          ▼
                       bff-service :8083 (Spring Security, rol gerente) ── 403 vendedor
   POST /api/bff/compras ──► exchange.compras ──(compra.procesar)──► cola.compras
   POST /api/bff/compras/procesar ◄── basicGet ── cola.compras
        ├─ OK    → ventas-service: POST /api/compras + POST /api/compras/{id}/tickets → basicAck
        │          (Oracle COMPRAS/TICKETS, PDF EFS → S3, boletas.queue y tickets.queue)
        └─ error → basicNack(requeue=false) ──► exchange.dlx ──(error.compra)──► cola.compras.dlq
```

| Método | Ruta (API Gateway → EC2 :8083) | Descripción |
|---|---|---|
| GET | `/api/bff/eventos` | Eventos disponibles (desde eventos-service) |
| POST | `/api/bff/compras` | **Productor**: publica la compra en `cola.compras` (202 PROCESANDO) |
| POST | `/api/bff/compras/procesar` | **Consumidor**: registra la compra, genera los tickets y devuelve el resumen |
| GET | `/api/bff/colas` | Mensajes pendientes en `cola.compras` y en la DLQ |
| GET | `/api/bff/colas/errores` | Mensajes de la DLQ con el motivo (`x-death`) |

**Roles:** el BFF es solo para el **gerente**; el **vendedor** recibe 403 (sigue pudiendo descargar tickets en ventas-service, como en la Semana 8).

**Pruebas:**
- `BffControllerTests` (unitarias): productor, consumidor (ack / DLQ), validaciones y roles, con RabbitMQ simulado.
- `ColaComprasIntegracionTests` (integración): levanta `rabbitmq:3.13-management` en Docker con Testcontainers y comprueba de punta a punta que la compra exitosa se confirma y que la fallida termina en `cola.compras.dlq` por el dead letter exchange. Corre en el pipeline; en un PC sin Docker se omite.

**Postman:** carpeta *EFT - BFF (cola de compras + DLQ)* de la colección (11 requests).

## Semana 8 (Sumativa) – Sistema asíncrono de tickets con dos colas

**Caso:** todo el sistema de tickets envía sus datos a la **cola 1**; si la operación falla, el ticket va a la
**cola 2**, que almacena todos los mensajes con error. Un endpoint adicional consume la cola 1 y guarda los
mensajes en la tabla nueva **`TICKETS_PROCESADOS`** de Oracle Cloud.

```
 Operación de ticket (generar / subir a S3 / modificar / eliminar)
        │ OK                                     │ falla (S3, EFS...)
        ▼                                        ▼
 tickets.exchange ─(ticket.procesar)─► COLA 1    tickets.dlx ─(ticket.error)─► COLA 2
                                     tickets.queue ──(rechazo: dead-letter)──► tickets.error.queue
                                           │
 POST /api/cola-tickets/consumir ──► valida ─► TICKETS_PROCESADOS (Oracle) ─► basicAck
                                           └─► inválido ─► basicReject(requeue=false) ─► COLA 2
```

| Elemento | Valor |
|---|---|
| Cola 1 | `tickets.queue` (durable, `x-dead-letter-exchange=tickets.dlx`, `x-dead-letter-routing-key=ticket.error`) |
| Exchange cola 1 | `tickets.exchange` (direct), routing key `ticket.procesar` |
| Cola 2 (errores) | `tickets.error.queue` (durable) |
| Dead letter exchange | `tickets.dlx` (direct), routing key `ticket.error` |
| Componente que envía a ambas colas | `TicketColaProductor` (`enviarACola1` / `enviarACola2`) |
| Consumidor | `TicketColaConsumidor` (ack manual; rechazo → cola 2) |
| Tabla nueva | `TICKETS_PROCESADOS` (MENSAJE_ID único) |
| Contenedor | `rabbitmq:3-management` en la EC2 (el mismo de la Semana 7) |

### Mensajes por operación de ticket

| Operación | Éxito → cola 1 | Falla → cola 2 |
|---|---|---|
| Generar tickets (`POST /api/compras/{id}/tickets`) | `GENERADO` (uno por ticket) | `SUBIR_S3` si S3 no responde |
| Subir a S3 (`POST /api/tickets/{id}/s3`, `/s3/pendientes`) | `SUBIDO_S3` | `SUBIR_S3` |
| Modificar (`PUT /api/tickets/{id}`) | `MODIFICADO` | `MODIFICAR` |
| Eliminar (`DELETE /api/tickets/{id}`) | `ELIMINADO` | `ELIMINAR` |
| Consumir: mensaje inválido o error al guardar | — | rechazo → dead-letter a la cola 2 |

### Endpoints nuevos (solo rol gerente)

| Método | Ruta | Qué hace |
|---|---|---|
| GET | `/api/cola-tickets` | Mensajes pendientes en la cola 1 y en la cola 2 |
| POST | `/api/cola-tickets/consumir` | Consume la cola 1 y guarda en `TICKETS_PROCESADOS` |
| GET | `/api/cola-tickets/procesados` | Registros de `TICKETS_PROCESADOS` |
| GET | `/api/cola-tickets/errores` | Mensajes de la cola 2 (sin sacarlos, nack + requeue) |
| POST | `/api/cola-tickets/simular-error` | Envía a la cola 1 un mensaje incompleto para probar la cola 2 |

### Roles (Azure AD B2C, claim `extension_consultaRole`)

| Rol | Permisos |
|---|---|
| `vendedor` | **Solo** `GET /api/tickets/descargar` (descargar tickets por usuario o evento) |
| `gerente` | Todos los demás endpoints (y también descargar) |
| Sin rol / sin token | 403 / 401 |

### API Gateway (rutas nuevas con el autorizador `AzureB2C-JWT`)

| Ruta | Integración (ANY) |
|---|---|
| GET `/api/cola-tickets` | `http://184.197.226.230:8082/api/cola-tickets` |
| POST `/api/cola-tickets/consumir` | `http://184.197.226.230:8082/api/cola-tickets/consumir` |
| GET `/api/cola-tickets/procesados` | `http://184.197.226.230:8082/api/cola-tickets/procesados` |
| GET `/api/cola-tickets/errores` | `http://184.197.226.230:8082/api/cola-tickets/errores` |
| POST `/api/cola-tickets/simular-error` | `http://184.197.226.230:8082/api/cola-tickets/simular-error` |

### Postman

Carpeta **Semana 8 - Sumativa**: A. Gerente (estado de colas → generar tickets → modificar → simular error →
**consumir** → cola 1 vacía y error en la cola 2 → ver errores → procesados en Oracle → estadísticas → eliminar →
consumir), B. Vendedor (descargar 200; estadísticas, generar y consumir 403) y C. Sin token (401).

---

## Semana 7 – Colas y mensajes asíncronos con RabbitMQ

**Caso:** la creación del resumen de compra (Semana 1) envía la **boleta** a una cola **RabbitMQ**, y un
**endpoint consumidor** la saca de la cola y la guarda en una **tabla nueva `BOLETAS`** de Oracle Cloud.

```
 POST /api/compras ──► ventas-service guarda la compra (COMPRAS)
                          │ PRODUCTOR (después del commit)
                          ▼
              boletas.exchange (direct) ──routing key "boleta.nueva"──► boletas.queue (durable)
                                                                             │ la boleta espera aquí
 POST /api/boletas/consumir ──► CONSUMIDOR: basicGet ─► guarda en BOLETAS (Oracle) ─► basicAck
```

### Servicio de colas (contenedor)

| Elemento | Valor |
|---|---|
| Contenedor | `rabbitmq` (imagen `rabbitmq:3-management`) en el mismo `compose.yml` de la EC2 |
| Interfaz de administración | `http://<ip-ec2>:15672` (abrir el puerto 15672 en el Security Group) |
| AMQP | puerto 5672, solo por la red interna de Docker (no se publica) |
| Usuario | secretos `RABBITMQ_USER` / `RABBITMQ_PASS` (el usuario `guest` solo funciona desde localhost) |
| Exchange | `boletas.exchange` (direct, durable) |
| Cola | `boletas.queue` (durable; los mensajes son persistentes) |
| Binding | `boletas.exchange` → `boletas.queue` con routing key `boleta.nueva` |
| Persistencia | volumen Docker `rabbitmq-data` |

El exchange, la cola y el binding los crea Spring (`RabbitMQConfig`) al conectarse.

### Endpoints nuevos (ventas-service)

| Método | Ruta | Rol | Qué hace |
|---|---|---|---|
| POST | `/api/compras` | gerente | Guarda la compra y **envía la boleta a la cola** (productor) |
| POST | `/api/boletas/enviar/{compraId}` | gerente | Productor manual: (re)envía la boleta de una compra → `202` |
| POST | `/api/boletas/consumir?maximo=50` | gerente | **Consumidor**: lee la cola y guarda en `BOLETAS` (descarta duplicados e inválidos) |
| GET | `/api/boletas/cola` | gerente, vendedor | Mensajes pendientes en `boletas.queue` |
| GET | `/api/boletas` | gerente, vendedor | Boletas guardadas en Oracle |

### Clases nuevas

| Archivo | Responsabilidad |
|---|---|
| `config/RabbitMQConfig.java` | Exchange, cola, binding y conversor JSON |
| `service/BoletaProductorService.java` | Publica la boleta (`convertAndSend`), después del commit de la compra |
| `service/BoletaConsumidorService.java` | `basicGet` con ack manual: guarda y recién entonces confirma (`basicAck`); si Oracle falla, `basicNack` y el mensaje vuelve a la cola |
| `model/Boleta.java` + `BoletaRepository` | Tabla `BOLETAS` (COMPRA_ID único) |
| `controller/BoletaController.java` | Endpoints de la tabla anterior |
| `BoletaControllerTests` | Productor, consumidor (ack, duplicado, inválido), estado de la cola y roles, con RabbitMQ simulado |

### API Gateway (rutas nuevas, con el autorizador `AzureB2C-JWT`)

| Ruta | Integración (ANY) |
|---|---|
| GET `/api/boletas` | `http://184.197.226.230:8082/api/boletas` |
| GET `/api/boletas/cola` | `http://184.197.226.230:8082/api/boletas/cola` |
| POST `/api/boletas/consumir` | `http://184.197.226.230:8082/api/boletas/consumir` |
| POST `/api/boletas/enviar/{id}` | `http://184.197.226.230:8082/api/boletas/enviar/{id}` |

### Postman

Carpeta **Semana 7 - RabbitMQ**: estado de la cola → comprar (la boleta queda en la cola) → estado (pendientes > 0)
→ reenvío manual → **consumir** (guardadas ≥ 1, el reenvío sale como duplicado) → cola vacía → boletas en Oracle
→ vendedor consulta (200) e intenta consumir (403).

---

## Semana 6 (Sumativa) – Gestión de usuarios con roles: Azure AD B2C + API Gateway + Spring Security

**Caso:** sistema de gestión de reservas de eventos con tickets. Todos los endpoints quedan registrados en el
**API Gateway**, y cada llamada necesita un **token JWT válido de Azure AD B2C**. Además, Spring Security
**autoriza por rol** según el *custom claim* `extension_consultaRole` del token.

```
 Usuario ──login (user flow B2C)──► token JWT con "extension_consultaRole": "gerente" | "vendedor"
    │
    └─► API Gateway ──(autorizador JWT: firma, iss, aud)──► EC2 ──► Spring Security ──(rol)──► controller
            │ sin token / token inválido → 401                       │ rol insuficiente → 403
```

### Requisitos del caso y endpoints

| Requisito | Endpoint | Rol |
|---|---|---|
| Generar tickets | `POST /api/compras/{id}/tickets` | gerente |
| Subir tickets a S3 | `POST /api/tickets/{id}/s3` · `POST /api/tickets/s3/pendientes` | gerente |
| Descargar tickets por usuario o evento | `GET /api/tickets/descargar?usuario=` · `?eventoId=` · `GET /api/tickets/{id}/pdf` | gerente, vendedor |
| Modificar detalles del ticket | `PUT /api/tickets/{id}` | gerente |
| Eliminar tickets específicos | `DELETE /api/tickets/{id}` | gerente |
| Estadísticas de ventas y reservas por evento | `GET /api/estadisticas/eventos` · `GET /api/estadisticas/eventos/{id}` | gerente, vendedor |

Regla general: **GET** (consultar) → `gerente` o `vendedor`; **POST / PUT / DELETE** → solo `gerente`.
`/actuator/health` es público (healthcheck de Docker).

### Roles (custom claim en Azure AD B2C)

| Paso en Azure | Detalle |
|---|---|
| Atributo de usuario | `consultaRole` (String) → en el token aparece como `extension_consultaRole` |
| User flow `B2C_1_CloudNativeG10_RegistroLogin` | Atributo marcado en **atributos de usuario** y en **notificaciones de la aplicación** |
| Formato del emisor (ISS) | Propiedades → compatibilidad de token → `https://<domain>/tfp/<tenant-id>/<policy>/v2.0/` (necesario para el autorizador del API Gateway) |
| Usuarios de prueba | Gerente (`gerente`, acceso completo) y vendedora (`vendedor`, solo consulta) |
| Token | Se ejecuta el user flow con respuesta a `https://jwt.ms` y se copia el token (dura 1 hora) |

### Cambios en el código

| Archivo | Cambio |
|---|---|
| `*/config/RolAzureConverter.java` | **Nuevo.** Lee `extension_consultaRole` del JWT y lo convierte en `ROLE_gerente` / `ROLE_vendedor` (sin distinguir mayúsculas) |
| `*/config/SecurityConfig.java` | GET `/api/**` → `hasAnyRole(gerente, vendedor)`; el resto → `hasRole(gerente)`; usa un `JwtAuthenticationConverter` con el convertidor anterior |
| `*/application.properties` | `issuer-uri` del user flow (formato `tfp`), `jwk-set-uri` (claves públicas del flujo) y `app.security.claim-rol` |
| Pruebas | `SeguridadTests`: sin token → 401, gerente → 200, vendedor GET → 200, vendedor POST/DELETE → 403, token sin rol → 403 |

| Variable / Secret | Valor |
|---|---|
| `ISSUER_URI` | `https://cloudnativeg10.b2clogin.com/tfp/d75d5096-c9b7-46bd-bf00-5498b3a931da/b2c_1_cloudnativeg10_registrologin/v2.0/` |
| `AUDIENCE` | `4b6c5993-ccad-4a90-b661-f28831404e77` |
| `JWK_SET_URI` (opcional, ya tiene valor por defecto) | `https://cloudnativeg10.b2clogin.com/cloudnativeg10.onmicrosoft.com/b2c_1_cloudnativeg10_registrologin/discovery/v2.0/keys` |
| `ROLE_CLAIM` (opcional) | `extension_consultaRole` |

### API Gateway (`CloudeNativeCDY2204`, id `wwyj9t8e6l`, stage `$default`)

URL de invocación: `https://wwyj9t8e6l.execute-api.us-east-1.amazonaws.com`

HTTP API con **todas** las rutas (24 rutas = método + path, sobre 16 integraciones) de ambos microservicios y el autorizador JWT `AzureB2C-JWT`
(emisor = `ISSUER_URI`, audiencia = `AUDIENCE`, origen `$request.header.Authorization`) adjunto a cada ruta.
Las integraciones son HTTP (método ANY) hacia `http://184.197.226.230:8081/...` (eventos) y `:8082/...` (ventas).
En el Gateway las variables de ruta se llaman `{id}` aunque en Spring se llamen `compraId` o `eventoId`.

| Integración (ANY) | Rutas |
|---|---|
| `:8081/api/eventos` | GET, POST `/api/eventos` |
| `:8081/api/eventos/{id}` | GET `/api/eventos/{id}` |
| `:8081/api/eventos/{id}/reservas` | POST `/api/eventos/{id}/reservas` |
| `:8082/api/compras` | GET, POST `/api/compras` |
| `:8082/api/compras/{id}` | GET, PUT `/api/compras/{id}` |
| `:8082/api/compras/{id}/resumen` | GET `/api/compras/{id}/resumen` |
| `:8082/api/compras/{id}/resumen/s3` | GET, POST, PUT, DELETE `/api/compras/{id}/resumen/s3` |
| `:8082/api/compras/{id}/tickets` | POST `/api/compras/{id}/tickets` |
| `:8082/api/tickets` | GET `/api/tickets` |
| `:8082/api/tickets/{id}` | GET, PUT, DELETE `/api/tickets/{id}` |
| `:8082/api/tickets/{id}/pdf` | GET `/api/tickets/{id}/pdf` |
| `:8082/api/tickets/{id}/s3` | POST `/api/tickets/{id}/s3` |
| `:8082/api/tickets/s3/pendientes` | POST `/api/tickets/s3/pendientes` |
| `:8082/api/tickets/descargar` | GET `/api/tickets/descargar` |
| `:8082/api/estadisticas/eventos` | GET `/api/estadisticas/eventos` |
| `:8082/api/estadisticas/eventos/{id}` | GET `/api/estadisticas/eventos/{id}` |

### Infraestructura de la Semana 6

| Recurso | Valor |
|---|---|
| EC2 | `CloudNativeCDY2204` (t3.small, Amazon Linux 2023) con IP elástica `184.197.226.230` |
| EFS | `CloudNativeCDY2204`, montado en `/mnt/efs` (también en `/etc/fstab`); el grupo de seguridad de la EC2 se asigna a los puntos de montaje (NFS 2049) |
| S3 | bucket `cloudenativebackets3` |
| Oracle | usuario/esquema `EVENTOS_S6` (tablas creadas por Hibernate), conexión con wallet en `~/eventos-app/wallet` |

### Pruebas en Postman

Carpeta **Semana 6 - Sumativa** de la colección: variables `tokenGerente` y `tokenVendedor` (token copiado desde jwt.ms
después de ejecutar el user flow; dura 1 hora). Subcarpetas: *A. Sin token* (401), *B. Gerente* (los 6 requisitos completos)
y *C. Vendedor* (consultas 200; generar, modificar y eliminar 403).

| Prueba | Resultado |
|---|---|
| Cualquier ruta del Gateway sin token | `401` (API Gateway) |
| Gerente: `POST {gateway}/api/compras/{id}/tickets` | `201` |
| Vendedor: `GET {gateway}/api/estadisticas/eventos` | `200` |
| Vendedor: `DELETE {gateway}/api/tickets/{id}` | `403` (Spring Security: rol insuficiente) |
| Directo a la EC2 sin token (`http://184.197.226.230:8082/api/compras`) | `401` (Spring Security) |

---

## Semana 5 – Spring Security + API Gateway + IDaaS (doble autenticación)

Todos los endpoints quedan protegidos **dos veces** con el mismo token JWT de Azure AD B2C:

1. **AWS API Gateway** (Semana 4): el autorizador JWT `AzureB2C-JWT` rechaza la petición si no trae un token válido.
2. **Spring Security** en cada microservicio (Semana 5): `eventos-service` y `ventas-service` funcionan como
   *resource server* OAuth2 y vuelven a validar el token. Así, quien llame directo a la IP de la EC2
   sin pasar por el Gateway también recibe **401**.

```
 Postman ──► API Gateway ──(autorizador JWT)──► EC2 :8082 ventas-service ──(Spring Security)──► controller
    │                                                     │ reenvía el mismo token (Bearer)
    └──────── directo a la EC2 sin token ──► 401          ▼
                                               eventos-service :8081 ──(Spring Security)──► controller
```

### Qué se agregó

| Archivo | Cambio |
|---|---|
| `*/pom.xml` | `spring-boot-starter-oauth2-resource-server` (incluye Spring Security) y `spring-security-test` |
| `*/config/SecurityConfig.java` | `SecurityFilterChain`: sin sesión (stateless), CSRF deshabilitado, `/actuator/health` público y todo lo demás autenticado con `oauth2ResourceServer().jwt()` |
| `*/application.properties` | `spring.security.oauth2.resourceserver.jwt.issuer-uri=${ISSUER_URI}` y `...jwt.audiences=${AUDIENCE}` |
| `client/EventosClient.java` | Reenvía el token de la petición original a `eventos-service` (propagación del token) |
| `compose.yml` + `ci-cd.yml` | Variables `ISSUER_URI` y `AUDIENCE` desde los secrets de GitHub hacia los contenedores |
| Pruebas | `@WithMockUser` en las pruebas existentes y `SeguridadTests` (sin token → 401, con token → 200, health sin token → 200) |
| Postman | OAuth 2.0 (Client Credentials) a nivel de colección y carpeta *Seguridad - Semana 5* |

### Cómo valida Spring Security el token

Con `issuer-uri`, Spring descarga `{issuer}/.well-known/openid-configuration` y las claves públicas de Azure,
y en cada petición verifica la **firma**, el **emisor** (`iss`), la **audiencia** (`aud`) y el **vencimiento** (`exp`).
Deben coincidir con el autorizador de API Gateway:

| Secret de GitHub | Valor |
|---|---|
| `ISSUER_URI` | `https://login.microsoftonline.com/d75d5096-c9b7-46bd-bf00-5498b3a931da/v2.0` |
| `AUDIENCE` | `4b6c5993-ccad-4a90-b661-f28831404e77` |

> Si estos secrets quedan vacíos, la aplicación no puede validar tokens. La EC2 necesita salida a Internet
> para descargar las claves de `login.microsoftonline.com`.

### Pruebas esperadas

| Prueba | Resultado |
|---|---|
| `GET http://<ec2>:8082/api/compras` sin token | `401` (Spring Security) |
| `GET http://<ec2>:8082/api/compras` con token | `200` |
| `GET http://<ec2>:8081/api/eventos` con token | `200` |
| `POST {gateway}/api/compras/1/resumen/s3` sin token | `401` (API Gateway) |
| `POST {gateway}/api/compras/1/resumen/s3` con token | `201` (pasa el Gateway y Spring Security) |
| `GET http://<ec2>:8082/actuator/health` | `200` sin token (healthcheck) |

---

## Semana 4 – API Manager (AWS API Gateway) + IDaaS (Azure AD B2C)

Los endpoints del resumen de compra (Semana 2) se publican a través de un **API Manager** y solo
se pueden consumir con un **token JWT** emitido por un **Identity as a Service**:

- **IDaaS:** Azure AD B2C. Registra y autentica a los usuarios y emite el token (JWT) firmado.
- **API Manager:** AWS API Gateway (HTTP API). Es la puerta de entrada única: recibe la petición,
  valida el token con un **autorizador JWT** y, si es válido, la reenvía a `ventas-service` en la EC2.

Esta semana no cambia el código de los microservicios: la seguridad se configura en Azure y en AWS.

```
                    (1) pide token (OAuth 2.0 Client Credentials)
 Postman ─────────────────────────────────────────────► Azure AD B2C
    │      ◄──────────────────── access token (JWT) ────  tenant cloudnativeg10
    │
    │ (2) GET /api/compras/1/resumen/s3
    │     Authorization: Bearer <JWT>
    ▼
 AWS API Gateway (HTTP API)
    │  autorizador JWT: valida firma, emisor (iss), audiencia (aud) y vencimiento (exp)
    │  ├─ sin token o token inválido ──► 401 Unauthorized (no llega a la EC2)
    │  └─ token válido
    ▼
 EC2 184.197.226.230:8082  ventas-service ──► Amazon S3 (resumenes/{id}/...)
```

### Requisitos de la Semana 4 y dónde se cumplen

| Requisito del caso | Implementación |
|---|---|
| Generar el resumen de compra como archivo físico descargable | `GET /api/compras/{id}/resumen` (PDF) |
| Subir el resumen a S3, en una carpeta con el número del resumen | `POST /api/compras/{id}/resumen/s3` → `resumenes/{id}/resumen-compra-{id}.pdf` |
| Modificar, descargar y borrar el archivo del resumen | `PUT`, `GET` y `DELETE /api/compras/{id}/resumen/s3` |
| Todos los endpoints inscritos en el API Gateway | Rutas de la tabla siguiente |
| Autenticados mediante el IDaaS | Autorizador JWT de API Gateway asociado a cada ruta, con tokens de Azure AD B2C |

### Rutas inscritas en API Gateway

URL base: `https://<API_ID>.execute-api.us-east-1.amazonaws.com/<stage>`

| Método | Ruta en el Gateway | Integración (URI HTTP) | Autorizador |
|---|---|---|---|
| GET    | `/api/compras/{id}/resumen`    | `http://184.197.226.230:8082/api/compras/{id}/resumen`    | JWT Azure B2C |
| POST   | `/api/compras/{id}/resumen/s3` | `http://184.197.226.230:8082/api/compras/{id}/resumen/s3` | JWT Azure B2C |
| GET    | `/api/compras/{id}/resumen/s3` | `http://184.197.226.230:8082/api/compras/{id}/resumen/s3` | JWT Azure B2C |
| PUT    | `/api/compras/{id}/resumen/s3` | `http://184.197.226.230:8082/api/compras/{id}/resumen/s3` | JWT Azure B2C |
| DELETE | `/api/compras/{id}/resumen/s3` | `http://184.197.226.230:8082/api/compras/{id}/resumen/s3` | JWT Azure B2C |

### Configuración en Azure AD B2C

| Elemento | Valor |
|---|---|
| Tenant (inquilino) | `cloudnativeg10.onmicrosoft.com` |
| Aplicación registrada | `frontduoc-cloudnativeg10` |
| Flujo de usuario | `B2C_1_CloudNativeG10_RegistroLogin` (registro e inicio de sesión) |
| Scope expuesto ("Exponer una API") | `azure_aws` |
| Permisos Microsoft Graph | `openid`, `offline_access`, `Application.Read.All`, `Application.ReadWrite.All` (con consentimiento de administrador) |
| Credencial | Client secret (el valor **no** se guarda en el repositorio) |

### Autorizador JWT en API Gateway

| Campo | Valor |
|---|---|
| Tipo | JWT |
| Origen de identidad | `$request.header.Authorization` |
| Emisor (issuer) | `https://login.microsoftonline.com/<TENANT_ID>/v2.0` |
| Audiencia | `<CLIENT_ID>` (Id. de aplicación de `frontduoc-cloudnativeg10`) |

El emisor y la audiencia deben coincidir exactamente con los claims `iss` y `aud` del token
(se pueden revisar pegando el token en https://jwt.ms).

### Obtener el token en Postman

Pestaña **Authorization → OAuth 2.0 → Get New Access Token**:

| Campo | Valor |
|---|---|
| Grant type | Client Credentials |
| Access Token URL | `https://login.microsoftonline.com/cloudnativeg10.onmicrosoft.com/oauth2/v2.0/token` |
| Client ID | `<CLIENT_ID>` |
| Client Secret | valor del client secret (no se versiona) |
| Scope | `https://cloudnativeg10.onmicrosoft.com/<CLIENT_ID>/.default` |

Luego **Use Token**: Postman envía el header `Authorization: Bearer <token>` en cada request.

### Pruebas esperadas

| Prueba | Resultado |
|---|---|
| Ruta del Gateway **sin** token | `401 {"message":"Unauthorized"}`: el Gateway la rechaza y no llega a la EC2 |
| Ruta del Gateway **con** token válido | `200 OK` con la respuesta de `ventas-service` |
| Ruta del Gateway con token vencido o de otra audiencia | `401 Unauthorized` |

> **Limitación de la Semana 4 (resuelta en la Semana 5 con Spring Security):** el autorizador protege solo la URL del
> Gateway. Quien conozca la IP de la EC2 todavía puede llamar directo a `:8082` sin token.
> En la Semana 5 se agrega **Spring Security** para que los microservicios también validen el JWT.

---

## Semana 3 – Tickets con Amazon EFS + Amazon S3

Sistema de gestión de reservas con **tickets personalizados**: por cada entrada de una compra se genera un
ticket PDF. El PDF se escribe primero en **Amazon EFS** (almacenamiento temporal compartido, montado en la EC2)
y luego se sube a **Amazon S3** (almacenamiento definitivo), organizado **por evento y por usuario**.

```
POST /api/compras/{id}/tickets
        │
        ▼
ventas-service ── TicketPdfService (1 PDF por entrada)
        │
        ▼
 EFS  /app/efs/tickets/evento-5/camila_correo.cl/ticket-12.pdf      (temporal)
        │   AlmacenamientoS3Service.subir(...)
        ▼
 S3   s3://<bucket>/tickets/evento-5/camila_correo.cl/ticket-12.pdf  (definitivo)
        │
        └── se borra el temporal de EFS; la tabla TICKETS guarda estado e historial
```

| Estado del ticket | Dónde está el PDF |
|---|---|
| `GENERADO_EFS` | Solo en EFS (se generó sin subida automática, o S3 falló) |
| `SUBIDO_S3` | En S3 (ya se borró de EFS) |

### Endpoints (ventas-service, `http://<host>:8082`)

| Método | Ruta | Requisito |
|---|---|---|
| POST   | `/api/compras/{id}/tickets` | **Generar tickets** (EFS) y subirlos automáticamente a S3. `?subirAutomaticamente=false` los deja solo en EFS |
| POST   | `/api/tickets/{id}/s3` | **Subir** un ticket a S3 |
| POST   | `/api/tickets/s3/pendientes` | Subir todos los tickets que siguen en EFS (opcional `?eventoId=`) |
| GET    | `/api/tickets?eventoId=&usuario=&estado=` | **Historial** de archivos generados con filtros |
| GET    | `/api/tickets/{id}` | Detalle de un ticket |
| GET    | `/api/tickets/{id}/pdf` | **Descargar** un ticket |
| GET    | `/api/tickets/descargar?eventoId=` / `?usuario=` | **Descargar por evento o por usuario** (ZIP con carpetas) |
| PUT    | `/api/tickets/{id}` | **Modificar** detalles (`nombreAsistente`, `sector`); sobrescribe el PDF en S3 |
| DELETE | `/api/tickets/{id}` | **Eliminar** un ticket (S3 + EFS + registro) |
| GET    | `/api/estadisticas/eventos` | **Estadísticas** de ventas y reservas por evento |
| GET    | `/api/estadisticas/eventos/{eventoId}` | Estadísticas de un evento |

Ejemplo de estadísticas:

```json
{
  "eventoId": 1, "evento": "Concierto Rock en el Parque",
  "comprasRealizadas": 4, "entradasVendidas": 9, "recaudacionTotal": 225000,
  "ticketsGenerados": 9, "ticketsEnEfs": 0, "ticketsEnS3": 9,
  "capacidad": 500, "entradasDisponibles": 491, "porcentajeOcupacion": 1.8
}
```

### Clases nuevas (ventas-service)

| Clase | Responsabilidad |
|---|---|
| `model/Ticket`, `model/EstadoTicket` | Tabla `TICKETS`: datos del ticket, ruta del archivo, estado y fechas (historial) |
| `repository/TicketRepository` | Búsqueda con filtros opcionales y conteo por evento/estado |
| `service/AlmacenamientoEfsService` | Lee/escribe/borra archivos en la carpeta del EFS (`java.nio.file.Files`) |
| `service/TicketPdfService` | Arma el PDF del ticket (OpenPDF) |
| `service/TicketService` | Flujo EFS → S3, historial, ZIP, modificar, eliminar |
| `service/EstadisticaService` | Ventas por evento (`GROUP BY` en BD) + tickets + capacidad desde eventos-service |
| `controller/TicketController`, `controller/EstadisticaController` | Endpoints |

## Semana 2 – Resumen de compra en Amazon S3

El resumen de cada compra se genera como **archivo PDF** y se administra en un bucket de **Amazon S3**.
Cada resumen se guarda en una **carpeta con el número de la compra**:

```
s3://<bucket>/
└── resumenes/
    ├── 1/
    │   └── resumen-compra-1.pdf
    ├── 2/
    │   └── resumen-compra-2.pdf
    └── ...
```

### Endpoints (ventas-service, `http://<host>:8082`)

| Método | Ruta | Descripción |
|---|---|---|
| GET    | `/api/compras/{id}/resumen`    | Genera el PDF del resumen y lo descarga (archivo físico) |
| POST   | `/api/compras/{id}/resumen/s3` | Genera el PDF y lo **sube** a `resumenes/{id}/` en S3 |
| GET    | `/api/compras/{id}/resumen/s3` | **Descarga** el PDF guardado en S3 |
| PUT    | `/api/compras/{id}/resumen/s3` | **Modifica** el PDF en S3: sin archivo lo regenera con los datos actuales; con `archivo` (form-data, PDF) lo reemplaza |
| DELETE | `/api/compras/{id}/resumen/s3` | **Elimina** el PDF de S3 (404 si no existe) |
| PUT    | `/api/compras/{id}`            | Corrige nombre y email del cliente (luego se regenera el resumen con PUT …/resumen/s3) |

Flujo para corregir un resumen con error:

1. `PUT /api/compras/{id}` con el nombre/email correcto.
2. `PUT /api/compras/{id}/resumen/s3` (sin archivo) → el PDF en S3 se regenera con los datos corregidos.

Respuesta de las operaciones en S3:

```json
{
  "idCompra": 1,
  "bucket": "mibucketduocs3msuarez",
  "key": "resumenes/1/resumen-compra-1.pdf",
  "tamanoBytes": 1843,
  "mensaje": "Resumen subido a S3"
}
```

| Código | Cuándo |
|---|---|
| 404 | La compra no existe, o el resumen no está en S3 (descargar/modificar/eliminar) |
| 400 | El archivo enviado para reemplazar no es PDF |
| 413 | El archivo supera 5 MB |
| 502 | Error al comunicarse con S3 (credenciales vencidas, bucket incorrecto) |

### Clases nuevas (ventas-service)

| Clase | Responsabilidad |
|---|---|
| `config/S3Config` | Crea el `S3Client` (AWS SDK v2) con las credenciales temporales del Learner Lab |
| `service/ResumenPdfService` | Arma el PDF del resumen (OpenPDF) |
| `service/AlmacenamientoS3Service` | Única clase que habla con S3: subir, descargar, existe, eliminar |
| `service/ResumenCompraService` | Lógica del caso: define la carpeta, valida existencia, coordina PDF + S3 |
| `controller/ResumenCompraController` | Expone los endpoints `/api/compras/{id}/resumen…` |

### Configuración de S3

- Bucket en `us-east-1` con **todo el acceso público bloqueado**: la aplicación accede con credenciales, no necesita acceso público.
- Variables de entorno de ventas-service: `S3_BUCKET`, `AWS_REGION`, `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN`.
- ⚠️ Las credenciales del Learner Lab **vencen al cerrar la sesión**: al iniciar una nueva, actualizar los 3 secrets `AWS_*` en GitHub y volver a ejecutar el workflow (*Re-run all jobs*).

## Puesta en marcha (paso a paso)

### 1. Base de datos Oracle Cloud

1. En OCI crea una **Autonomous Database** (Always Free sirve), tipo *Transaction Processing*.
2. En la base de datos → **Network** → *Access control list*: agrega la **IP elástica de tu EC2**
   (y tu IP pública si quieres probar desde tu PC).
3. En la misma sección pon **Mutual TLS (mTLS) authentication: Not required**. Así te conectas por TLS
   **sin wallet**, que es mucho más simple en Docker.
4. **Database connection** → elige *TLS* y copia la cadena del servicio `_tp`. Tu `DB_URL` queda así:

   ```
   jdbc:oracle:thin:@(description= (retry_count=20)(retry_delay=3)(address=(protocol=tcps)(port=1521)(host=adb.sa-santiago-1.oraclecloud.com))(connect_data=(service_name=xxxx_eventosdb_tp.adb.oraclecloud.com))(security=(ssl_server_dn_match=yes)))
   ```

   (es `jdbc:oracle:thin:@` + la cadena copiada tal cual).
5. Usuario: `ADMIN` (o uno que crees) y su contraseña. **Evita en la contraseña los caracteres
   `'` `"` `$` y `\`**, porque se pasan por variables de entorno.

Las tablas `EVENTOS` y `COMPRAS` las crea Hibernate solo al iniciar (`ddl-auto=update`).
Si la tabla de eventos está vacía, `eventos-service` carga 3 eventos de ejemplo
(se desactiva con `APP_DATOS_INICIALES=false`).

### 2. Docker Hub

Crea un **Access Token** en Docker Hub (*Account settings → Personal access tokens*, permiso Read & Write).
Las imágenes se publican como `<usuario>/eventos-service` y `<usuario>/ventas-service`.

### 3. Instancia EC2 (Amazon Linux 2023)

Security Group – reglas de entrada: **22** (SSH), **8081** y **8082** (TCP, 0.0.0.0/0).

```bash
sudo dnf update -y
sudo dnf install -y docker
sudo systemctl enable --now docker
sudo usermod -aG docker ec2-user

# Plugin docker compose (no viene con el paquete docker de Amazon Linux)
sudo mkdir -p /usr/local/lib/docker/cli-plugins
sudo curl -SL https://github.com/docker/compose/releases/latest/download/docker-compose-linux-x86_64 \
  -o /usr/local/lib/docker/cli-plugins/docker-compose
sudo chmod +x /usr/local/lib/docker/cli-plugins/docker-compose

# Cierra la sesión SSH y vuelve a entrar para que aplique el grupo docker
docker compose version
```

> Recomendado: una instancia `t3.small` (2 GB). Con `t2.micro`/`t3.micro` (1 GB) corre igual,
> pero conviene agregar swap: `sudo dd if=/dev/zero of=/swapfile bs=1M count=1024 && sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile`

### 3b. Amazon EFS (Semana 3)

1. Consola AWS → **EFS** → **Crear sistema de archivos** → nombre `efs-eventos`, VPC por defecto → **Crear**.
2. En el EFS → pestaña **Red** → **Administrar**: en cada zona de disponibilidad asigna el **grupo de seguridad de la EC2** → Guardar.
3. En el grupo de seguridad de la EC2 agrega la regla de entrada **NFS (TCP 2049)** con origen **el mismo grupo de seguridad**
   (así la EC2 puede hablar con el EFS).
4. En la EC2:

```bash
sudo mkdir -p /mnt/efs
# Comando "Adjuntar" -> "Mediante el cliente NFS" del EFS, cambiando el destino a /mnt/efs:
sudo mount -t nfs4 -o nfsvers=4.1,rsize=1048576,wsize=1048576,hard,timeo=600,retrans=2,noresvport \
  fs-XXXXXXXX.efs.us-east-1.amazonaws.com:/ /mnt/efs
df -h | grep efs

# Montaje permanente (sobrevive a reinicios): agregar esta línea a /etc/fstab
#   fs-XXXXXXXX.efs.us-east-1.amazonaws.com:/ /mnt/efs nfs4 nfsvers=4.1,rsize=1048576,wsize=1048576,hard,timeo=600,retrans=2,noresvport,_netdev 0 0
sudo nano /etc/fstab
sudo mount -a
```

El pipeline verifica que `/mnt/efs` esté montado y crea `/mnt/efs/tickets` con dueño UID 1000
(el usuario sin privilegios del contenedor).

### 4. Secrets en GitHub

En el repositorio: **Settings → Secrets and variables → Actions → New repository secret**

| Secret | Valor |
|---|---|
| `DOCKERHUB_USERNAME` | tu usuario de Docker Hub |
| `DOCKERHUB_TOKEN` | el access token de Docker Hub |
| `EC2_HOST` | IP elástica de la EC2 |
| `EC2_USER` | `ec2-user` |
| `EC2_SSH_KEY` | contenido completo del archivo `.pem` (incluye las líneas BEGIN/END) |
| `DB_URL` | la URL JDBC del paso 1 |
| `DB_USERNAME` | usuario/esquema de Oracle (`EVENTOS_S6`) |
| `DB_PASSWORD` | contraseña de Oracle |
| `S3_BUCKET` | nombre del bucket (Semana 2) |
| `AWS_ACCESS_KEY_ID` | Learner Lab → AWS Details (Semana 2) |
| `AWS_SECRET_ACCESS_KEY` | Learner Lab → AWS Details (Semana 2) |
| `AWS_SESSION_TOKEN` | Learner Lab → AWS Details (Semana 2) |
| `ISSUER_URI` | Emisor del token del user flow de Azure, formato `tfp` (Semana 6) |
| `AUDIENCE` | Id. de aplicación (cliente) de Azure (Semana 5) |
| `RABBITMQ_USER` / `RABBITMQ_PASS` | Usuario y clave del contenedor RabbitMQ (Semana 7) |

### 5. Desplegar

Cada `git push` a `main` ejecuta el pipeline:

1. **test** – compila y corre las pruebas de ambos microservicios (H2 en memoria, no toca Oracle).
2. **docker** – construye las imágenes y las publica en Docker Hub con tags `latest` y `sha-<commit>`.
3. **deploy** – copia `compose.yml` a la EC2, crea el `.env` con los secrets y ejecuta
   `docker compose pull && docker compose up -d --wait`. El job falla si los servicios no quedan *healthy*.

Los *pull requests* a `main` solo ejecutan las pruebas.

Verificación en la EC2:

```bash
cd ~/eventos-app
docker compose ps
docker compose logs -f eventos-service
```

---

## Ejecutar en tu PC

Requisitos: Java 21 y Maven (o el Maven que trae IntelliJ / VS Code).

Sin Oracle (H2 en archivo, perfil `local`):

```bash
# Terminal 1
cd eventos-service
mvn spring-boot:run -Dspring-boot.run.profiles=local

# Terminal 2
cd ventas-service
mvn spring-boot:run -Dspring-boot.run.profiles=local
```

Con Oracle: define las variables `DB_URL`, `DB_USERNAME` y `DB_PASSWORD` y ejecuta sin perfil.

Solo pruebas:

```bash
mvn -f eventos-service/pom.xml verify
mvn -f ventas-service/pom.xml verify
```

Con Docker (usa las imágenes publicadas en Docker Hub): copia `.env.example` a `.env`, complétalo y ejecuta `docker compose up -d`.

## Pruebas con Postman

Importa `postman/Eventos-CloudNative.postman_collection.json`. En las variables de la colección
cambia `host` por la IP elástica de la EC2 (o deja `localhost`). Ejecuta las requests en orden:
el *Crear evento* guarda el `eventoId` que usa *Comprar entradas*. Cada request trae tests que
validan el código de respuesta y el cálculo del total.

## Estructura

```
.
├── .github/workflows/ci-cd.yml    # Pipeline CI/CD
├── compose.yml                    # Despliegue de ambos servicios en EC2
├── .env.example                   # Plantilla de variables (el .env real no se sube)
├── postman/                       # Colección de pruebas
├── eventos-service/
│   ├── Dockerfile                 # Multi-stage, usuario no-root
│   └── src/main/java/cl/duoc/eventos/
│       ├── controller/  service/  repository/  model/  dto/  exception/
│       └── DatosIniciales.java
└── ventas-service/
    ├── Dockerfile
    └── src/main/java/cl/duoc/ventas/
        ├── client/EventosClient.java   # Llamada REST a eventos-service
        └── controller/  service/  repository/  model/  dto/  exception/
```

## Buenas prácticas aplicadas

- Arquitectura por capas (controller → service → repository) y DTOs separados de las entidades.
- Validación de entrada con Bean Validation y manejo centralizado de errores (`@RestControllerAdvice`).
- Credenciales solo en variables de entorno / GitHub Secrets; nada sensible en el repositorio.
- Pruebas automáticas con MockMvc en el pipeline; el despliegue solo ocurre si pasan.
- Imágenes multi-stage, livianas (JRE Alpine) y ejecutadas con usuario sin privilegios.
- Healthchecks con Spring Boot Actuator; `ventas-service` espera a que `eventos-service` esté sano.
- Imágenes versionadas por commit (`sha-<commit>`) para saber exactamente qué versión está en la EC2.
- Descuento de entradas atómico en la base de datos para evitar sobreventa.
