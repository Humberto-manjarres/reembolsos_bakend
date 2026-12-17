# Registro de decisiones — DS-BE-20261118-17w5
Inicio: 09:07 · Fin de la Parte 1: 10:52 · Fin: 11:04

> **Nota posterior a la entrega:** después de la hora de fin (11:04) agregué el contenedor de la app al `docker-compose.yml` (`Dockerfile`, `.dockerignore`), para que el servicio pueda ejecutarse y verificarse con un solo comando. No cambia la lógica del servicio.

## Supuestos
| # | Supuesto | Por qué lo asumí | Qué cambiaría si es falso |
|---|---|---|---|
| S-01 | La fecha de solicitud es la fecha del servidor en America/Bogota al recibir el POST; el plazo se cumple si `fechaSolicitud − fechaAtencion ≤ 90` días (el día 90 se acepta). | El contrato no envía fecha de solicitud; "hasta 90 días" incluye el día 90. | Agregar `fechaSolicitud` al cuerpo o cambiar `≤` por `<` en un solo método. |
| S-02 | Si aplican varios motivos de rechazo, se informa el primero en este orden: `ASEGURADO_NO_ACTIVO`, `FUERA_DE_VIGENCIA`, `FUERA_DE_PLAZO`. Los dos primeros nombres los definí yo (el enunciado solo nombra `FUERA_DE_PLAZO`). | La respuesta tiene un solo `motivoRechazo`; el orden va de lo más general a lo más específico. | Devolver una lista de motivos o reordenar las validaciones. |
| S-03 | Los rechazos se guardan y responden 201 con `estado=RECHAZADO`. | El contrato lo indica (201 con APROBADO o RECHAZADO) y la semilla tiene un rechazado (RB-0004). | — |
| S-04 | Los reembolsos aprobados con valor > 0 de la semilla (RB-0001, RB-0005, RB-0007) ya los pagó el sistema anterior: `estadoPago=ENVIADA`, `ordenPago` nula y sin fila en el outbox. | No tengo su orden; encolarlos haría pagar de nuevo la historia. | Insertarlos en `pago_pendiente` como `VERIFICAR` para que se consulte el SPT antes de pagar. |
| S-05 | Los acumulados de la semilla son la suma exacta de las filas aprobadas de la muestra (p. ej. POL-101 año 2025-08-01 = 120.000, aunque RB-0001 implica 280.000 consumidos antes). | El enunciado dice que las filas son una muestra; no invento consumos que no veo. | Cargar los acumulados reales del legacy en la migración. |
| S-06 | RB-0006 (ASE-05, hoy RETIRADO) se aprobó cuando el asegurado estaba activo; el estado del asegurado es el actual. | Es la única lectura que hace consistente la semilla. | — |
| S-07 | Cuando el saldo del tope es menor que el valor calculado, se aprueba por el saldo (parcial); con saldo 0 se aprueba con valor 0 y `estadoPago=NO_APLICA`. Un aprobado con valor 0 igual consume deducible. | "No superes el saldo del tope" limita, no rechaza; RB-0002 y RB-0003 muestran aprobados en 0 que consumen deducible. | Rechazar con un motivo `TOPE_AGOTADO` (nuevo valor del enum). |
| S-08 | Año póliza: `desde = inicio_vigencia + n años completos`, `hasta = min(desde + 1 año − 1 día, fin_vigencia)`. | Definición del glosario; recortar al fin de vigencia evita mostrar un año que la póliza no cubre. | Cambiar `AnioPoliza`. |
| S-09 | `Idempotency-Key` es obligatoria y debe ser UUID; sin ella o mal formada → 400. | El contrato dice que la app la envía en cada solicitud; sin ella no puedo garantizar "sin duplicados". | Permitir procesar sin clave (perdiendo la garantía). |
| S-10 | Reintento con la misma clave y la misma solicitud → 201 con el mismo cuerpo (y `estadoPago` actual); misma clave con otra solicitud → 422. | El cliente debe ver lo mismo que la primera vez; 422 es lo que propone el borrador IETF de `Idempotency-Key` para reutilización con otro cuerpo. | Responder 409 o 200 en el reintento. |
| S-11 | Una factura (`nitEmisor` + `numeroFactura`) solo puede aprobarse una vez; un segundo intento aprobado → 409 (código no listado en el contrato). | INC-8834: el doble envío desde la app puede llegar con otra clave. | Rechazar con motivo `FACTURA_DUPLICADA` y 201. |
| S-12 | `fechaAtencion` futura → 400; `valorFactura` decimal o ≤ 0 → 400; `diagnosticoCie10` debe cumplir `^[A-Z][0-9]{2}[0-9A-Z]{0,4}$`. | "400 si el cuerpo es inválido"; el ejemplo del log es `F321`. | Ajustar `CampoInvalidoException` en el caso de uso. |
| S-13 | `GET /asegurados/{id}/acumulados`: `fecha` es opcional (por defecto hoy); si la fecha no está dentro de la vigencia → 400. | Sin vigencia no existe año póliza que mostrar. | Devolver 404 o ceros. |
| S-14 | Un 503 con código `FUERA_DE_HORARIO` significa que la orden no se creó; cualquier otro 503, 5xx o timeout es ambiguo. | Es un rechazo explícito por horario; el enunciado solo advierte la ambigüedad en general. | Tratarlo también como ambiguo (pasar a `VERIFICAR`); el diseño ya lo soporta. |
| S-15 | El SPT responde 401 si la `X-Api-Key` no es válida, y `GET ?referenciaCliente` devuelve una lista de objetos con al menos `ordenId`. | El contrato no lo detalla. | Ajustar el mapeo del adapter y la prueba de contrato. |
| S-16 | `GET /reembolsos/{id}` no devuelve `diagnosticoCie10`. | Minimización (Ley 1581): la app no lo necesita para mostrar el avance del pago. | Descifrarlo y agregarlo al DTO. |
| S-17 | El token de servicio es uno solo, compartido por la app, en `Authorization: Bearer <token>`. | "Token de servicio de la app"; no se espera un proveedor real. | Pasar a OAuth2 Resource Server (JWT) sin tocar los controllers. |
| S-18 | La app es un cliente de confianza: el servicio no valida que el asegurado del token sea el dueño del reembolso. | El token es de servicio, no de usuario. | Propagar la identidad del usuario y validar la propiedad. |
| S-19 | Los datos bancarios se leen del asegurado al momento de enviar la orden, no al aprobar. | Evita una segunda copia de datos sensibles. | Copiarlos (cifrados) al outbox al aprobar. |
| S-20 | El servicio corre con 3 instancias, pero el diseño no depende de ese número (el cupo de 5 rps es global). | §6 del enunciado y el escalado a 6 del incidente. | — |

## Decisiones

### D-01 Java 17 + Spring Boot 4.2 con WebFlux
- **Tema:** stack
- **Contexto:** lenguaje y marco libres; servicio con mucha E/S (BD, SPT) y pico de 200 solicitudes/min.
- **Alternativas consideradas:** Spring MVC con JDBC (más simple, modelo bloqueante, pool de hilos); Spring MVC con hilos virtuales (requiere Java 21, el proyecto está en 17); Node/NestJS (no es mi stack principal).
- **Decisión:** Spring Boot 4.2, WebFlux, Java 17 (ya generado en el proyecto).
- **Por qué:** es el stack que domino y el no bloqueante aprovecha bien pocas conexiones con E/S lenta.
- **Consecuencias y trade-offs:** código reactivo más difícil de depurar; se prohíbe `block()` en productivo.
- **Dónde se ve:** `build.gradle`, `CLAUDE.md`.

### D-02 PostgreSQL con R2DBC
- **Tema:** datos
- **Contexto:** BD relacional obligatoria; necesito bloqueo de fila, `ON CONFLICT`, `SKIP LOCKED` e índices parciales.
- **Alternativas consideradas:** MySQL (no tiene índices parciales); JDBC en `boundedElastic` (mezcla bloqueante en un stack reactivo).
- **Decisión:** PostgreSQL 17 con `r2dbc-postgresql`.
- **Por qué:** Postgres tiene todas las primitivas de concurrencia que usa el diseño y R2DBC es coherente con WebFlux.
- **Consecuencias y trade-offs:** R2DBC no tiene lazy loading ni relaciones; uso `DatabaseClient` con SQL explícito donde importa.
- **Dónde se ve:** `build.gradle`, `application.yml`, `*_r2dbc`.

### D-03 Flyway para esquema y semilla
- **Tema:** datos
- **Contexto:** "todo debe correr con un solo comando" y la semilla de §4.1 es obligatoria.
- **Alternativas consideradas:** `schema.sql` con el inicializador de R2DBC (sin versionado); Liquibase (más verboso).
- **Decisión:** Flyway con `V1__esquema.sql`, `V2__datos_semilla.sql` y la migración Java `V3__CifrarDatosSemilla`; `spring.flyway.group=true`.
- **Por qué:** versionado simple en SQL plano; el arranque deja la BD lista.
- **Consecuencias y trade-offs:** Flyway usa JDBC (driver adicional y URL JDBC aparte de la R2DBC).
- **Dónde se ve:** `src/main/resources/db/migration`, `application.yml`.

### D-04 Arquitectura hexagonal con la estructura de paquetes fija
- **Tema:** arquitectura
- **Contexto:** el servicio debe quedar listo para que un junior lo extienda (GUIA-EXTENSION).
- **Alternativas consideradas:** capas clásicas controller/service/repository (más rápida de escribir, mezcla reglas y tecnología).
- **Decisión:** dominio (modelo + gateways + casos de uso) sin Spring; adapters en `infraestructure`.
- **Por qué:** las reglas de negocio se prueban sin BD ni HTTP y cada extensión tiene un lugar obvio.
- **Consecuencias y trade-offs:** más archivos; se aceptan cuatro desviaciones documentadas (scheduler, cifrado, `TransaccionGateway`, asegurado con su póliza).
- **Dónde se ve:** `CLAUDE.md`, `docs/DISENO.md` §10.

### D-05 Acumulados persistidos por año póliza
- **Tema:** diseño
- **Contexto:** la causa raíz del incidente fue calcular acumulados en línea leyendo 412.000 reembolsos por solicitud.
- **Alternativas consideradas:** `SUM` en SQL sobre `reembolso` con índice (sigue siendo O(n) por póliza y no se puede bloquear fácilmente); caché en memoria (no compartida entre 3 instancias, se pierde al reiniciar).
- **Decisión:** tablas `acumulado_deducible` y `acumulado_asegurado`, actualizadas en la misma transacción que el reembolso.
- **Por qué:** costo constante por solicitud (2 filas por PK), sin importar el tamaño de la póliza.
- **Consecuencias y trade-offs:** dato derivado que puede desalinearse; mitigado con transacción única y consulta de conciliación (RIESGOS.md).
- **Dónde se ve:** `V1__esquema.sql`, `AcumuladoAdapter`.

### D-06 Deducible por ámbito (póliza en familiares, asegurado en colectivas) y tope por asegurado
- **Tema:** diseño
- **Contexto:** el glosario y la confirmación de negocio (09:05:30) exigen deducible por póliza en familiares y por asegurado en colectivas; 2.9.0 lo unificó por póliza (INC-8830) y 2.8.4 lo hace por asegurado en todas.
- **Alternativas consideradas:** una tabla `acumulado_poliza` + `acumulado_asegurado` con columnas usadas según el tipo (confuso); una sola tabla de acumulados con todo (mezcla dos reglas).
- **Decisión:** `acumulado_deducible(ambito, ambito_id, anio)` y `acumulado_asegurado(asegurado_id, anio)`; el ámbito se decide en `ClaveDeducible.de(poliza, aseguradoId)`.
- **Por qué:** cada tabla controla una sola regla; cambiar la regla es cambiar un método, sin migrar esquema. Además da la granularidad de bloqueo correcta.
- **Consecuencias y trade-offs:** dos filas bloqueadas por solicitud aprobada.
- **Dónde se ve:** `ClaveDeducible`, `ReembolsoUseCaseTest` (regresión INC-8830).

### D-07 Bloqueo pesimista con SELECT … FOR UPDATE en transacción reactiva
- **Tema:** patrón
- **Contexto:** dos solicitudes de la misma familia pueden consumir el mismo saldo de deducible a la vez.
- **Alternativas consideradas:** `UPDATE` condicional atómico con `RETURNING` (la regla de cálculo quedaría en SQL y necesito dos valores encadenados); bloqueo optimista con versión (reintentos en el pico); aislamiento SERIALIZABLE (fallos de serialización a reintentar).
- **Decisión:** `TransactionalOperator` + `SELECT … FOR UPDATE`, siempre primero la fila de deducible y luego la de tope.
- **Por qué:** la regla queda en Java y probada con unitarias; el orden fijo evita interbloqueos; la contención real es mínima (≤ 7 asegurados por familia, colectivas por asegurado).
- **Consecuencias y trade-offs:** la transacción mantiene la conexión mientras calcula (milisegundos); requiere `TransaccionGateway` en el dominio.
- **Dónde se ve:** `AcumuladoAdapter`, `TransaccionAdapter`, `docs/DISENO.md` §3.3 y §9.3.

### D-08 Fila de acumulado creada al primer uso con INSERT … ON CONFLICT DO NOTHING
- **Tema:** datos
- **Contexto:** el primer reembolso de un año póliza no tiene fila que bloquear.
- **Alternativas consideradas:** precrear filas al iniciar cada año (proceso batch y 1.150.000 filas por año); `SELECT` y luego `INSERT` (carrera entre dos instancias).
- **Decisión:** `INSERT … ON CONFLICT DO NOTHING` y luego `SELECT … FOR UPDATE`, en la misma transacción.
- **Por qué:** es atómico; si otra transacción la está creando, Postgres espera y no falla.
- **Consecuencias y trade-offs:** una sentencia extra por fila (sub-milisegundo).
- **Dónde se ve:** `AcumuladoAdapter`.

### D-09 Año póliza como Value Object
- **Tema:** diseño
- **Contexto:** deducible y tope se cuentan por año póliza según la fecha de atención, con bordes (aniversario, fin de vigencia).
- **Alternativas consideradas:** calcularlo en SQL; usar año calendario (incorrecto para POL-101 y POL-102).
- **Decisión:** `AnioPoliza(desde, hasta)` calculado por `Poliza.anioPolizaDe(fecha)`.
- **Por qué:** regla pura, inmutable y probada con las pólizas de la semilla.
- **Consecuencias y trade-offs:** inicio el 29 de febrero se documenta pero no se prueba.
- **Dónde se ve:** `domain/model/poliza/AnioPoliza`, `PolizaTest`.

### D-10 Dinero en pesos enteros (BIGINT / long) con truncamiento por división entera
- **Tema:** datos
- **Contexto:** valores en pesos enteros; el reembolso se trunca.
- **Alternativas consideradas:** `BigDecimal`/`NUMERIC` (más pesado, el redondeo hay que configurarlo); `double` (errores de precisión).
- **Decisión:** `long` y `BIGINT`; `(factura − deducible) * porcentaje / 100`.
- **Por qué:** exacto, simple y la división entera de valores positivos ya trunca.
- **Consecuencias y trade-offs:** si algún día hay centavos o moneda extranjera, hay que migrar.
- **Dónde se ve:** `ReembolsoUseCase`, `V1__esquema.sql`.

### D-11 Idempotencia persistente en la fila del reembolso
- **Tema:** patrón
- **Contexto:** la app reintenta hasta dos veces con la misma clave; 3 instancias sin afinidad que pueden reiniciarse; la caché en memoria de 2.9.0 duplicó un reembolso (INC-8834).
- **Alternativas consideradas:** tabla `solicitud_idempotente` aparte (permite expirar claves, pero son dos escrituras a coordinar); Redis (tecnología nueva); caché en memoria (causa del incidente).
- **Decisión:** columnas `clave_idempotencia` (UUID, índice único) y `hash_solicitud` en `reembolso`, escritas en la misma transacción.
- **Por qué:** no puede existir reembolso sin clave ni clave sin reembolso; la BD resuelve la carrera entre instancias.
- **Consecuencias y trade-offs:** las claves no expiran (16 bytes por fila); los errores 400/404 no se guardan (son determinísticos).
- **Dónde se ve:** `ux_reembolso_clave_idempotencia`, `ReembolsoUseCase` pasos 4 y 8.

### D-12 Huella SHA-256 de los campos que deciden la solicitud
- **Tema:** seguridad
- **Contexto:** detectar la misma clave reutilizada con otro cuerpo sin guardar datos sensibles en claro.
- **Alternativas consideradas:** guardar el cuerpo completo (datos sensibles); hash de todo el cuerpo incluido el diagnóstico (un CIE-10 se revierte por fuerza bruta); HMAC con clave (otra clave que administrar).
- **Decisión:** SHA-256 de `aseguradoId|fechaAtencion|tipoGasto|numeroFactura|nitEmisor|valorFactura`.
- **Por qué:** cubre todo lo que cambia la decisión y no incluye datos sensibles.
- **Consecuencias y trade-offs:** dos solicitudes que solo difieren en el diagnóstico se tratan como la misma (no cambia la decisión).
- **Dónde se ve:** `ReembolsoUseCase`.

### D-13 Una factura aprobada una sola vez
- **Tema:** datos
- **Contexto:** un doble envío desde la app puede llegar con otra `Idempotency-Key`.
- **Alternativas consideradas:** no controlarlo (riesgo de doble pago); rechazar con 201 y motivo nuevo.
- **Decisión:** índice único parcial `(nit_emisor, numero_factura) WHERE estado='APROBADO'` → 409.
- **Por qué:** la BD lo garantiza incluso entre instancias; un rechazo previo no bloquea un envío válido posterior.
- **Consecuencias y trade-offs:** 409 no está en la lista del contrato (S-11).
- **Dónde se ve:** `ux_reembolso_factura_aprobada`, `GlobalExceptionHandler`.

### D-14 Pago al SPT fuera de la solicitud con outbox transaccional
- **Tema:** arquitectura
- **Contexto:** p95 ≤ 600 ms, la app corta a 3 s, el SPT tiene p99 de 7 s, horario restringido y 5 rps máximo.
- **Alternativas consideradas:** llamada síncrona (rompe el p95 y duplica al reintentar); RabbitMQ (otro componente y sin atomicidad con la BD sin outbox de todos modos).
- **Decisión:** fila `pago_pendiente` en la misma transacción del reembolso; un proceso programado la envía.
- **Por qué:** o se guardan reembolso, acumulados y pago pendiente, o nada; la solicitud nunca espera al SPT.
- **Consecuencias y trade-offs:** el pago es eventual (`estadoPago=PENDIENTE` hasta confirmarse); la app consulta `GET /reembolsos/{id}`.
- **Dónde se ve:** `pago_pendiente`, `PagoUseCase`, `PagoScheduler`.

### D-15 Reparto entre instancias con FOR UPDATE SKIP LOCKED y lease
- **Tema:** patrón
- **Contexto:** las 3 instancias ejecutan el proceso; ninguna fila debe enviarse dos veces a la vez.
- **Alternativas consideradas:** una sola instancia líder (advisory lock de sesión, complejo con pool R2DBC); ShedLock (dependencia nueva).
- **Decisión:** reclamo con `SKIP LOCKED` que mueve `proximo_intento_en` 60 s adelante (lease); el envío ocurre fuera de la transacción.
- **Por qué:** sin dependencias, sin bloqueos largos, y si una instancia muere la fila vuelve a estar disponible sola.
- **Consecuencias y trade-offs:** si el envío dura más que el lease otra instancia podría tomarlo; el lease (60 s) es 6 veces el timeout (10 s) y el 409 del SPT cubre el caso.
- **Dónde se ve:** `PagoPendienteAdapter`.

### D-16 Límite global de 5 llamadas por segundo en la BD
- **Tema:** rendimiento
- **Contexto:** el SPT acepta máximo 5 rps de Cóndor Salud, sumando todas las instancias (que en el incidente pasaron de 3 a 6).
- **Alternativas consideradas:** limitador local por instancia de 5/3 rps (se rompe al escalar); Resilience4j RateLimiter (también local, dependencia nueva).
- **Decisión:** fila única `control_envio_spt`; cada segundo una sola instancia gana el cupo con un `UPDATE … WHERE ventana_desde <= now() − 1 s` y hace como máximo 5 llamadas espaciadas 200 ms.
- **Por qué:** una sentencia atómica, independiente del número de instancias; 5 rps = 300/min > 200/min del pico.
- **Consecuencias y trade-offs:** una escritura por segundo en la BD; precisión de ventana fija (no deslizante), compensada con el espaciado.
- **Dónde se ve:** `PagoPendienteAdapter.reservarCupoEnvio`, `PagoUseCase`.

### D-17 Reintentos con backoff y consulta antes de reenviar
- **Tema:** patrón
- **Contexto:** un 503 o un timeout pueden ocurrir con la orden ya creada; el SPT solo deduplica 24 h y luego paga de nuevo.
- **Alternativas consideradas:** reenviar siempre y confiar en el 409 (paga doble si pasan más de 24 h, p. ej. de sábado 19:59 a lunes 06:00 = 34 h); no reintentar (pagos perdidos).
- **Decisión:** `referenciaCliente` = id sin guion; tras resultado ambiguo, estado `VERIFICAR` y `GET ?referenciaCliente` antes de cualquier nuevo POST; backoff exponencial 30 s → 30 min con jitter, máximo 12 intentos → `FALLIDA`.
- **Por qué:** nunca hay un segundo POST sin haber comprobado que el primero no existe (la consulta cubre 90 días).
- **Consecuencias y trade-offs:** una llamada extra tras cada ambigüedad (cuenta para el cupo).
- **Dónde se ve:** `PagoUseCase`, `docs/DISENO.md` §5.2.

### D-18 No enviar fuera del horario del SPT
- **Tema:** operación
- **Contexto:** el SPT responde 503 `FUERA_DE_HORARIO` fuera de lunes a sábado 06:00–20:00.
- **Alternativas consideradas:** intentar siempre y reprogramar al recibir el 503 (llamadas inútiles toda la noche).
- **Decisión:** el proceso no reclama filas fuera del horario (Bogotá, configurable); si igual recibe `FUERA_DE_HORARIO`, reprograma a la próxima apertura sin contar intento.
- **Por qué:** ahorra cupo y evita que la noche agote los 12 intentos.
- **Consecuencias y trade-offs:** el horario queda duplicado en configuración; si el SPT lo cambia hay que actualizar la variable.
- **Dónde se ve:** `HorarioSpt`, `application.yml`.

### D-19 Disparo del outbox con @Scheduled reactivo
- **Tema:** stack
- **Contexto:** hay que ejecutar el envío periódicamente sin `subscribe()` manual.
- **Alternativas consideradas:** `Flux.interval` + `subscribe()` (prohibido en productivo y sin manejo de ciclo de vida); Quartz (dependencia y tablas nuevas).
- **Decisión:** `@Scheduled(fixedDelay)` sobre un método que devuelve `Mono<Void>` (Spring 6.1+ se suscribe), en `entry_points/scheduler/pago`.
- **Por qué:** cero dependencias y el siguiente ciclo empieza cuando termina el anterior.
- **Consecuencias y trade-offs:** un paquete nuevo hermano de `reactive_web` en la estructura fija.
- **Dónde se ve:** `PagoScheduler`.

### D-20 Token de servicio desde variable de entorno con Spring Security
- **Tema:** seguridad
- **Contexto:** todos los endpoints exigen el token de servicio de la app; no se espera un proveedor real.
- **Alternativas consideradas:** Keycloak / JWT (infraestructura que el enunciado no pide); `WebFilter` manual (reimplementa lo que Security ya da: 401, cadena de filtros, `denyAll`).
- **Decisión:** `AuthenticationWebFilter` con un convertidor de `Authorization: Bearer` y un `ReactiveAuthenticationManager` que compara con `APP_TOKEN_SERVICIO` en tiempo constante (`MessageDigest.isEqual`); rutas no declaradas `denyAll`.
- **Por qué:** simple, sin secretos en archivos, y migrable a JWT cambiando solo el paquete `security`.
- **Consecuencias y trade-offs:** un único secreto compartido; rotarlo exige coordinar con la app.
- **Dónde se ve:** `infraestructure/entry_points/reactive_web/security`.

### D-21 Cifrado AES-256-GCM en la aplicación
- **Tema:** seguridad
- **Contexto:** documento, diagnóstico y cuenta son sensibles (Ley 1581) y deben protegerse en almacenamiento.
- **Alternativas consideradas:** `pgcrypto` (la clave viaja a la BD en cada consulta y puede quedar en sus logs); cifrado de disco (no protege de quien consulta la BD o un respaldo); no cifrar.
- **Decisión:** AES/GCM con IV aleatorio de 12 bytes, clave de 256 bits desde `CIFRADO_CLAVE_V1`, formato `v1:<base64>`; cifrado/descifrado en los adapters R2DBC.
- **Por qué:** cifrado autenticado estándar del JDK, sin dependencias; el prefijo permite rotar la clave.
- **Consecuencias y trade-offs:** no se puede filtrar ni ordenar por esos campos en SQL; perder la clave = perder los datos.
- **Dónde se ve:** `CifradorAesGcm`, `AseguradoAdapter`, `ReembolsoAdapter`.

### D-22 Sin blind index
- **Tema:** seguridad
- **Contexto:** con cifrado aleatorio no se puede buscar por igualdad.
- **Alternativas consideradas:** columna HMAC por campo (necesaria solo si se busca por documento o cuenta).
- **Decisión:** no crear blind index.
- **Por qué:** ninguna consulta del servicio filtra por documento, cuenta o diagnóstico; todo es por `aseguradoId` o `id`.
- **Consecuencias y trade-offs:** si se requiere buscar por documento, se agrega `numero_documento_hmac` con otra clave.
- **Dónde se ve:** `docs/DISENO.md` §6.

### D-23 Cifrado de la semilla con migración Java de Flyway
- **Tema:** datos
- **Contexto:** la semilla trae documentos y cuentas en claro y la clave solo está en el entorno.
- **Alternativas consideradas:** valores ya cifrados en el SQL (atan la semilla a una clave fija); cifrar al arrancar con un runner (datos en claro confirmados en la BD hasta que corre).
- **Decisión:** `V3__CifrarDatosSemilla` (bean `JavaMigration`) cifra lo que no tenga prefijo `v1:`; `spring.flyway.group=true` ejecuta V2 y V3 en la misma transacción.
- **Por qué:** los datos en claro nunca quedan confirmados y la semilla funciona con cualquier clave.
- **Consecuencias y trade-offs:** una migración Java (JDBC, solo al arrancar).
- **Dónde se ve:** `infraestructure/driven_adapters/reactive_repository/cifrado/V3__CifrarDatosSemilla`.

### D-24 Logs sin datos sensibles
- **Tema:** seguridad
- **Contexto:** 2.9.0 registró el cuerpo con documento, CIE-10 y cuenta (08:02:31).
- **Alternativas consideradas:** enmascarar con un filtro de logback (frágil ante formatos nuevos).
- **Decisión:** no registrar cuerpos; `@ToString.Exclude` en campos sensibles de dominio, DTO, entities y request al SPT; logs solo con ids; mensajes de error sin valores; WebClient sin `wiretap`.
- **Por qué:** lo que no se escribe no se filtra; una prueba con `CapturedOutput` lo verifica.
- **Consecuencias y trade-offs:** soporte tiene menos detalle; usa `reembolsoId` para consultar.
- **Dónde se ve:** modelos con `@ToString.Exclude`, `GlobalExceptionHandler`, prueba de logs.

### D-25 Minimización de datos hacia la app y el SPT
- **Tema:** seguridad
- **Contexto:** los datos sensibles no pueden enviarse a sistemas que no los necesiten.
- **Alternativas consideradas:** devolver todos los campos del reembolso; enviar al SPT el nombre o el diagnóstico en el concepto.
- **Decisión:** el diagnóstico no se devuelve ni se envía al SPT; al SPT van solo los datos de pago; `concepto = "Reembolso RB0009"`; el flujo de decisión lee el asegurado sin documento ni cuenta (`consultarAsegurado` vs `consultarDatosPago`).
- **Por qué:** cada componente ve solo lo que usa.
- **Consecuencias y trade-offs:** si la app necesita el diagnóstico, hay que agregarlo explícitamente.
- **Dónde se ve:** `ReembolsoDTO`, `SptOrdenPagoRequest`, `AseguradoGateway`.

### D-26 Simulador del SPT como subproyecto Gradle
- **Tema:** pruebas
- **Contexto:** el SPT debe simularse con latencia, errores y horario configurables.
- **Alternativas consideradas:** WireMock en contenedor (difícil modelar deduplicación 24 h y "503 tras crear"); controladores con perfil dentro del mismo servicio (mezcla un sistema falso con el productivo).
- **Decisión:** subproyecto `spt-simulador` (WebFlux, estado en memoria) configurado por variables de entorno, levantado por docker compose.
- **Por qué:** reproduce el comportamiento con estado (409 con `ordenId` original, ventana de 24 h, 503 ambiguo) y queda separado del servicio.
- **Consecuencias y trade-offs:** no sigue la arquitectura hexagonal (es un doble de prueba); el estado se pierde al reiniciarlo.
- **Dónde se ve:** `spt-simulador/`, `docker-compose.yml`.

### D-27 Prueba de contrato del lado consumidor con HttpServer del JDK
- **Tema:** pruebas
- **Contexto:** hay que verificar las llamadas del servicio contra el contrato del SPT.
- **Alternativas consideradas:** Pact (broker y verificación del proveedor, que no controlamos); Spring Cloud Contract (configuración pesada para 120 min); WireMock (dependencia nueva).
- **Decisión:** el adapter real contra un `HttpServer` del JDK que valida método, ruta, encabezados y cuerpo según §4.2 y responde cada variante del contrato.
- **Por qué:** sin dependencias, rápido, y prueba también lo que **no** debe enviarse.
- **Consecuencias y trade-offs:** el contrato está escrito a mano en la prueba; si el SPT cambia, hay que actualizarla.
- **Dónde se ve:** `SptConsumerAdapterContratoTest`.

### D-28 Validación de entrada con excepciones de dominio
- **Tema:** diseño
- **Contexto:** 400 si el cuerpo es inválido, reportando todos los campos.
- **Alternativas consideradas:** Bean Validation (`@Valid`, dependencia nueva y reglas repartidas en anotaciones).
- **Decisión:** `CampoObligatorioException` y `CampoInvalidoException` en el caso de uso; JSON mal formado, enum inválido y decimal en `valorFactura` → `ServerWebInputException` → 400.
- **Por qué:** todas las reglas en un solo lugar y probadas con unitarias.
- **Consecuencias y trade-offs:** más código manual de validación.
- **Dónde se ve:** `ReembolsoUseCase`, `GlobalExceptionHandler`.

### D-29 Identificador de reembolso por secuencia
- **Tema:** datos
- **Contexto:** la semilla usa `RB-0001`…`RB-0008` y la `referenciaCliente` del SPT solo admite letras y números.
- **Alternativas consideradas:** UUID (no legible, 36 caracteres > 20 del SPT).
- **Decisión:** `reembolso_seq` desde 9, formato `RB-%04d`; `referenciaCliente` = id sin guion.
- **Por qué:** coherente con la semilla y cabe en el contrato del SPT.
- **Consecuencias y trade-offs:** la secuencia puede tener huecos por rollbacks (aceptable).
- **Dónde se ve:** `V1__esquema.sql`, `ReembolsoAdapter.siguienteId`.

### D-30 Zona horaria America/Bogota con Clock inyectable
- **Tema:** diseño
- **Contexto:** plazo de 90 días, año póliza y horario del SPT dependen de la fecha local; las pruebas necesitan fechas fijas.
- **Alternativas consideradas:** `LocalDate.now()` del sistema (depende del contenedor, normalmente UTC: entre 19:00 y 24:00 de Colombia daría el día siguiente).
- **Decisión:** bean `Clock` en `America/Bogota` inyectado en los casos de uso.
- **Por qué:** fechas correctas en cualquier servidor y pruebas determinísticas.
- **Consecuencias y trade-offs:** ninguna relevante.
- **Dónde se ve:** `UsecaseConfig`.

### D-31 Mapeo de errores HTTP
- **Tema:** diseño
- **Contexto:** el contrato fija 201/400/401/404; hay casos que no cubre.
- **Alternativas consideradas:** responder 400 para todo lo no previsto.
- **Decisión:** 400 (obligatorios, formato, JSON), 401 (token), 404 (asegurado o reembolso), 409 (factura ya aprobada), 422 (clave reutilizada con otra solicitud), 500 genérico sin detalle técnico; un único `GlobalExceptionHandler` con `ErrorResponse`.
- **Por qué:** cada código le dice a la app qué hacer (corregir, no reintentar, reintentar).
- **Consecuencias y trade-offs:** 409 y 422 no están en el contrato (S-10, S-11).
- **Dónde se ve:** `GlobalExceptionHandler`.

### D-32 Un solo comando con docker compose
- **Tema:** operación
- **Contexto:** "todo debe correr localmente con un solo comando".
- **Alternativas consideradas:** `bootRun` + Postgres instalado (depende de la máquina).
- **Decisión:** `docker compose up -d --build` levanta Postgres y la app (healthcheck y `depends_on`); el simulador del SPT no se implementó (Parte 2 pendiente); valores de desarrollo solo en el compose / `.env` local, nunca en `application.yml`.
- **Por qué:** reproducible en cualquier máquina con Docker.
- **Consecuencias y trade-offs:** el compose tiene secretos de desarrollo visibles (marcados "solo local").
- **Dónde se ve:** `docker-compose.yml`, `.env.example`, `README.md`.

### D-33 Estrategia de pruebas
- **Tema:** pruebas
- **Contexto:** pruebas unitarias de cada regla con la semilla, prueba de contrato y una verificación no funcional, ejecutables con un comando.
- **Alternativas consideradas:** pruebas de integración con BD real para todo (Testcontainers: más lentas y requieren Docker en `./gradlew test`).
- **Decisión:** unitarias con Mockito + StepVerifier (casos de uso con los casos de la semilla y la regresión INC-8830), WebTestClient para controllers y seguridad. `./gradlew test`: 76 pruebas, 0 fallos, sin infraestructura.
  - **Probé automáticamente:** reglas de rechazo, año póliza, deducible por póliza/asegurado, tope, truncamiento, idempotencia (lógica), factura duplicada, validación de entrada, seguridad por token, mapeo de errores.
  - **Probé a mano contra Postgres 17 real** (`docker compose` + `bootRun`): Flyway V1/V2, los 3 endpoints, idempotencia (misma clave → mismo id; otra huella → 422), factura duplicada → 409, sin token → 401, deducible por asegurado en colectiva (ASE-08: 70.000 de saldo → reembolso 99.000, no por póliza). **Concurrencia: 10 solicitudes en paralelo** de 1.000.000 para ASE-07 con saldo de tope 7.865.000 → 8 × 900.000 + 1 × 665.000 + 1 × 0 = exactamente 7.865.000; tope final 8.000.000, saldo 0, sin errores ni interbloqueos en el log.
  - **No probé:** la concurrencia de forma automática (requiere Testcontainers), la Parte 2 (no implementada) ni la carga (sin k6).
- **Por qué:** máximo valor por minuto: las reglas son la parte que más falla y se prueban en milisegundos; el bloqueo solo se puede probar de verdad contra la BD.
- **Consecuencias y trade-offs:** la corrección del SQL concurrente se apoya en diseño y en una prueba manual repetible, no en una prueba de regresión automática.
- **Dónde se ve:** `src/test/java/...`, `README.md` (curl de prueba manual).

### D-34 Prueba de carga con k6 en Docker
- **Tema:** rendimiento
- **Contexto:** medir POST /reembolsos contra p95 ≤ 600 ms a 200 solicitudes/min.
- **Alternativas consideradas:** JMeter (pesado); Gatling (otra build); `curl` en bucle (no controla la tasa de llegada).
- **Decisión:** k6 con `constant-arrival-rate` 200/min durante 2 min, claves y facturas únicas por iteración, umbral `p(95)<600`, ejecutado con la imagen `grafana/k6` (sin instalar nada).
- **Por qué:** controla la tasa como el pico real y falla sola si no cumple.
- **Consecuencias y trade-offs:** medido en una máquina local con 1 instancia; no representa producción (registro las condiciones).
- **Dónde se ve:** **no se ejecutó por tiempo**: el script `carga/post-reembolsos.js` no existe y no hay medición. Es la decisión de herramienta para cuando se haga (ver "Lo que dejé fuera y por qué").

### D-35 Lo que decidí no hacer
- **Tema:** otro
- **Contexto:** 120 minutos; el enunciado pide no agregar endpoints ni entidades.
- **Alternativas consideradas:** Circuit breaker (Resilience4j), caché, Actuator/métricas, paginación, endpoint de reconsideración, reproceso de `FALLIDA` por API.
- **Decisión:** no implementarlos.
- **Por qué:** el outbox ya aísla los fallos del SPT (un circuit breaker no agrega protección en la ruta de la solicitud); no hay listados que paginar; la reconsideración se documenta en GUIA-EXTENSION.
- **Consecuencias y trade-offs:** sin health check HTTP (el compose verifica el puerto); `FALLIDA` se reprocesa por SQL.
- **Dónde se ve:** esta sección y "Si tuviera más tiempo".

### D-36 Asegurado (404) antes que la consulta de idempotencia
- **Tema:** diseño
- **Contexto:** `CLAUDE.md` fija el orden "asegurado existe → idempotencia" y `docs/DISENO.md` §3.4 pone la idempotencia primero.
- **Alternativas consideradas:** idempotencia primero (ahorra una lectura por PK en los reintentos); asegurado primero.
- **Decisión:** obligatorios → formato → asegurado (404) → clave de idempotencia → reglas de rechazo → transacción, como dice `CLAUDE.md` (fuente que prevalece).
- **Por qué:** el resultado es el mismo en todos los casos (un reembolso nunca existe para un asegurado inexistente, por la FK), y se conserva un único orden documentado.
- **Consecuencias y trade-offs:** un reintento hace una lectura por PK más (< 1 ms).
- **Dónde se ve:** `ReembolsoUseCase.crearReembolso`.

### D-37 DTO propio para la respuesta del POST
- **Tema:** diseño
- **Contexto:** el contrato del POST devuelve solo `id, estado, motivoRechazo, valorDeducible, valorReembolsado, estadoPago`; el GET devuelve todos los campos menos el diagnóstico.
- **Alternativas consideradas:** reutilizar `ReembolsoDTO` en ambos (más campos de los que pide el contrato); `@JsonInclude(NON_NULL)` (oculta `motivoRechazo`/`ordenPago` nulos, que el contrato muestra como nulos).
- **Decisión:** `ReembolsoCreadoDTO` para el 201 y `ReembolsoDTO` para el GET, ambos desde `ReembolsoTransformer`.
- **Por qué:** cada respuesta muestra exactamente su contrato; minimización de datos.
- **Consecuencias y trade-offs:** una clase más en `entry_points/reactive_web/reembolso`.
- **Dónde se ve:** `ReembolsoCreadoDTO`, `ReembolsoControllerTest.crearResponde201SoloConLosCamposDelContrato`.

### D-38 Validar en el caso de uso el largo de numeroFactura y nitEmisor, y normalizar con trim
- **Tema:** diseño
- **Contexto:** las columnas son `VARCHAR(30)` y `VARCHAR(20)`; un valor más largo haría fallar el INSERT con 500. Los espacios alrededor cambiarían la huella y permitirían esquivar el índice único de factura.
- **Alternativas consideradas:** dejar que la BD falle (500 sin explicación); ampliar las columnas.
- **Decisión:** `CampoInvalidoException` (400) si `numeroFactura` > 30 o `nitEmisor` > 20; `trim` de `aseguradoId`, `numeroFactura`, `nitEmisor` y `diagnosticoCie10` antes de calcular la huella y de persistir.
- **Por qué:** el error es del cliente y debe salir como 400; la misma factura con espacios es la misma factura.
- **Consecuencias y trade-offs:** no se normalizan mayúsculas (`fe-1` y `FE-1` son facturas distintas).
- **Dónde se ve:** `ReembolsoUseCase.camposInvalidos`, `normalizar`; `ReembolsoUseCaseTest.laHuellaIgnoraEspaciosAlrededor`.

### D-39 Solo la violación de índice único (SQLSTATE 23505) se traduce a RestriccionUnicaException
- **Tema:** datos
- **Contexto:** `CLAUDE.md` dice traducir `DataIntegrityViolationException`, pero esa clase también cubre FK y CHECK violados; tratarlos como "factura duplicada" respondería 409 por un error real.
- **Alternativas consideradas:** traducir toda `DataIntegrityViolationException` (convención original).
- **Decisión:** se traduce `DuplicateKeyException` o cualquier `R2dbcException` con SQLSTATE `23505` en la cadena de causas; lo demás sigue como error inesperado (500 con `log.error`). Afina la convención de `CLAUDE.md` sin cambiar su intención.
- **Por qué:** 409 solo cuando de verdad hay un duplicado.
- **Consecuencias y trade-offs:** depende del código SQLSTATE de Postgres (estándar).
- **Dónde se ve:** `ReembolsoAdapter.esViolacionUnica`, `ReembolsoAdapterTest`.

### D-40 Decimal en valorFactura se rechaza por configuración de Jackson, probada con @WebFluxTest
- **Tema:** pruebas
- **Contexto:** se verificó que Jackson 3 (Boot 4), con su configuración por defecto, convierte `1500.5` en `1500` sin error (la prueba con `bindToController` lo mostró).
- **Alternativas consideradas:** deserializador propio en el DTO; recibir `BigDecimal` y validar en el caso de uso; configurar el codec a mano en la prueba (no probaría `application.yml`).
- **Decisión:** `spring.jackson.deserialization.accept-float-as-int: false` en `application.yml` y una prueba `@WebFluxTest` que carga la configuración real (decimal → 400, entero → 201).
- **Por qué:** una línea de configuración, y la prueba falla si alguien la quita.
- **Consecuencias y trade-offs:** las pruebas con `bindToController` no ven esta regla; está cubierta por el slice.
- **Dónde se ve:** `application.yml`, `ReembolsoControllerConfiguracionTest`.

### D-41 Token comparado por SHA-256 en tiempo constante y arranque fallido sin token
- **Tema:** seguridad
- **Contexto:** `MessageDigest.isEqual` sobre los bytes crudos revela la longitud del token esperado; con `APP_TOKEN_SERVICIO` vacío, un `Bearer` vacío podría coincidir.
- **Alternativas consideradas:** `String.equals` (no es de tiempo constante); `isEqual` sobre los bytes crudos.
- **Decisión:** se comparan los SHA-256 de ambos con `MessageDigest.isEqual`; si el token configurado está vacío, la aplicación no arranca; `APP_TOKEN_SERVICIO` no tiene valor por defecto en `application.yml`.
- **Por qué:** la duración no depende del contenido ni de la longitud, y no existe la configuración insegura.
- **Consecuencias y trade-offs:** un hash por solicitud (microsegundos).
- **Dónde se ve:** `TokenServicioAuthenticationManager`, `TokenServicioAuthenticationManagerTest`.

### D-42 Se elimina ReembolsosApplicationTests (contextLoads)
- **Tema:** pruebas
- **Contexto:** `contextLoads` levanta R2DBC y Flyway contra Postgres; sin BD, `./gradlew test` falla.
- **Alternativas consideradas:** Testcontainers (P2, dependencias nuevas y Docker obligatorio en `./gradlew test`); excluir autoconfiguraciones en la prueba (no prueba nada útil).
- **Decisión:** eliminarla; el cableado web y de seguridad se prueba con `@WebFluxTest` (`SecurityConfigTest`, `ReembolsoControllerConfiguracionTest`).
- **Por qué:** `./gradlew test` corre sin infraestructura, con un solo comando.
- **Consecuencias y trade-offs:** el arranque completo (beans R2DBC, Flyway, SQL) solo se verifica con `bootRun` contra Postgres (prueba manual).
- **Dónde se ve:** `src/test/java` (sin `ReembolsosApplicationTests`).

### D-43 Recortes de implementación de la Parte 1
- **Tema:** proceso
- **Contexto:** la Parte 1 se implementó antes que la Parte 2; varias piezas del diseño solo sirven para la Parte 2.
- **Alternativas consideradas:** implementar todo el árbol de `CLAUDE.md` desde el inicio.
- **Decisión:** (1) los gateways de acumulado reciben `ClaveDeducible` en lugar de `(ambito, ambitoId)`; (2) el plazo de 90 días es una constante del caso de uso, no una propiedad; (3) no se crearon todavía `DatosPago`, `consultarDatosPago`, `AseguradoRow`, `EstadoEnvio` ni `@EnableScheduling` (sin uso en la Parte 1); (4) `PagoPendienteAdapter` solo registra la fila del outbox; (5) la semilla queda **en claro** hasta la Fase 8 (V3 de cifrado); (6) `docker-compose.yml` levanta Postgres y la app (imagen multi-etapa desde el `Dockerfile`); el simulador del SPT entra con la Parte 2.
- **Por qué:** gateways y modelos solo con lo que usa un caso de uso implementado; menos código sin probar.
- **Consecuencias y trade-offs:** mientras no se haga la Fase 8, documento y cuenta de la semilla están en claro en la BD local. `docker compose up -d --build` levanta BD + app sin JDK instalado; la imagen compila sin correr pruebas (se corren con `./gradlew test`).
- **Dónde se ve:** `AcumuladoGateway`, `ReembolsoUseCase.PLAZO_SOLICITUD_DIAS`, `docker-compose.yml`, `V2__datos_semilla.sql`.

> **Posterior a la entrega (rama `lab/outbox_spt`, Fase 6):** D-44 a D-50 son supuestos tomados al implementar el envío al SPT por outbox. Están marcados como **supuesto** y pendientes de confirmar.

### D-44 (supuesto) Parámetros del outbox como constantes del caso de uso; solo el horario es configurable
- **Tema:** proceso
- **Contexto:** DISENO §10.4 propone `spt.max-intentos`, `spt.lease`, `spt.backoff-*` como propiedades.
- **Alternativas consideradas:** todas como propiedades (más cableado y un objeto de configuración nuevo en el dominio).
- **Decisión:** 5 llamadas por ciclo, 200 ms entre inicios, lease 60 s, 12 intentos y backoff 30 s → 30 min son constantes de `PagoUseCase` (como el plazo de 90 días, D-43); el horario (`SPT_HORARIO_DIAS`, `SPT_HORARIO_APERTURA`, `SPT_HORARIO_CIERRE`) y el intervalo (`SPT_INTERVALO_ENVIO`) sí son variables de entorno.
- **Por qué:** el horario hay que ampliarlo para la demo con el simulador; el resto sale del contrato y no cambia por ambiente.
- **Consecuencias y trade-offs:** cambiar un límite exige recompilar.
- **Dónde se ve:** `PagoUseCase`, `UsecaseConfig.horarioSpt`, `application.yml`.

### D-45 (supuesto) Backoff sin jitter
- **Tema:** patrón
- **Contexto:** DISENO §5.4 propone ±20 % de jitter.
- **Alternativas consideradas:** jitter aleatorio (pruebas no deterministas o un generador inyectado).
- **Decisión:** `min(30 s · 2^(intentos−1), 30 min)` sin jitter.
- **Por qué:** el cupo global de 5 llamadas por segundo ya impide que los reintentos se amontonen sobre el SPT.
- **Consecuencias y trade-offs:** filas que fallaron juntas se reintentan juntas, pero siguen limitadas por el cupo.
- **Dónde se ve:** `PagoUseCase.backoff`.

### D-46 (supuesto) Cómo cuenta cada resultado del SPT
- **Tema:** integración
- **Contexto:** DISENO §5.2 no dice si 401/403 ni el GET vacío cuentan intento.
- **Decisión:** cuentan intento: ambiguo (timeout, conexión, 5xx, 503 sin `FUERA_DE_HORARIO`, 201/409 sin `ordenId`, otros estados) y 401/403 (conservan el estado; el adapter registra `log.error`). No cuentan: `FUERA_DE_HORARIO` y el GET vacío (vuelve a `PENDIENTE` de inmediato). 400 → `FALLIDA` en el primer intento. Al llegar a 12 intentos → `FALLIDA` con `log.error`.
- **Por qué:** una llave mal configurada no debe reintentar para siempre; el horario y el GET vacío no son fallos.
- **Consecuencias y trade-offs:** con la llave mal configurada durante ~4 h, los pagos quedan `FALLIDA` y hay que reprocesarlos a mano.
- **Dónde se ve:** `PagoUseCase.aplicarResultadoEnvio`, `aplicarResultadoConsulta`.

### D-47 (supuesto) Formatos de respuesta del SPT
- **Tema:** integración
- **Contexto:** el contrato no fija el cuerpo del 503 ni el del 400, y S-15 asume la forma del GET.
- **Decisión:** 503 es `FUERA_DE_HORARIO` si el cuerpo contiene ese texto (sin depender del nombre del campo); el GET devuelve un arreglo JSON de órdenes con `ordenId` y se toma la primera; el cuerpo del 400 no se lee (puede repetir valores enviados) y se registra solo "HTTP 400".
- **Por qué:** la lectura más tolerante que no expone datos sensibles.
- **Consecuencias y trade-offs:** si el GET viene envuelto en un objeto, se trata como ambiguo y se reintenta; se ajusta en el adapter y en la prueba de contrato (Fase 9).
- **Dónde se ve:** `SptConsumerAdapter`, `SptConsumerAdapterTest`.

### D-48 (supuesto) `FUERA_DE_HORARIO` con el reloj local abierto
- **Tema:** operación
- **Contexto:** si los relojes de la app y del SPT difieren en el borde de la ventana (06:00), reprogramar a "la próxima apertura" retrasaría el pago un día.
- **Decisión:** si para el reloj local el SPT está abierto, se reintenta en 30 s sin contar intento; si está cerrado, a la próxima apertura.
- **Por qué:** evita perder un día por segundos de diferencia de reloj.
- **Consecuencias y trade-offs:** algunas llamadas extra en el borde de la ventana (todas dentro del cupo).
- **Dónde se ve:** `PagoUseCase.reprogramarFueraDeHorario`, `HorarioSpt`.

### D-49 (supuesto) Confirmación en una transacción del caso de uso; las transiciones no retroceden una fila confirmada
- **Tema:** patrón
- **Contexto:** DISENO §5.2 ponía la transacción dentro del adapter (`registrarEnvioConfirmado`).
- **Decisión:** `PagoUseCase` envuelve `PagoPendienteGateway.marcarEnviada` y `ReembolsoGateway.registrarOrdenPago` en `TransaccionGateway.enTransaccion` (la misma unidad de trabajo del reembolso). Todo `UPDATE` posterior al envío exige `estado IN ('PENDIENTE','VERIFICAR')`.
- **Por qué:** cada adapter toca solo su tabla y la regla "los dos o ninguno" queda visible y probada en el caso de uso; si otra instancia ya confirmó la fila (lease vencido), nadie la retrocede.
- **Consecuencias y trade-offs:** `PagoUseCase` depende de cinco gateways.
- **Dónde se ve:** `PagoUseCase.confirmar`, `PagoPendienteAdapter`.

### D-50 (supuesto) Envío apagado en docker compose hasta tener el simulador
- **Tema:** operación
- **Contexto:** el compose aún no levanta el simulador del SPT (Fase 7); con el envío encendido, cada pago agotaría sus 12 intentos y quedaría `FALLIDA`.
- **Decisión:** `PagoScheduler` se puede apagar con `SPT_ENVIO_HABILITADO=false` (por defecto `true` en `application.yml`); el compose lo deja en `false` y define `SPT_API_KEY` y `SPT_URL` solo de desarrollo. La app no arranca sin `SPT_API_KEY` (como el token, D-41).
- **Por qué:** `docker compose up` sigue funcionando con un comando sin dañar los pagos pendientes.
- **Consecuencias y trade-offs:** en compose los aprobados quedan `PENDIENTE` hasta la Fase 7, que debe poner `SPT_ENVIO_HABILITADO=true`.
- **Dónde se ve:** `PagoScheduler`, `docker-compose.yml`, `.env.example`.

## Lo que dejé fuera y por qué

Prioricé que la Parte 1 funcionara y estuviera verificada contra Postgres real (incluida la concurrencia), y documentar la Parte 3. La Parte 2 está diseñada (`docs/DISENO.md` §5–§7, D-14 a D-27) pero **no implementada**:

- **Envío al SPT por outbox:** solo se registra la fila `pago_pendiente` en la misma transacción del reembolso; falta el proceso `@Scheduled` que reclama con `FOR UPDATE SKIP LOCKED` y envía. Consecuencia: los aprobados quedan `PENDIENTE` (no se pierden, pero no se pagan).
- **Consulta GET antes de reenviar:** el estado `VERIFICAR` (`GET ?referenciaCliente`) tras 503 o timeout, que evita el doble pago cuando la orden sí se creó o han pasado más de 24 h. No implementado.
- **Límite de 5 rps:** el cupo global en `control_envio_spt` no está implementado (sin envío no hay nada que limitar).
- **Cifrado AES-256-GCM** de documento, cuenta y diagnóstico, y la migración V3 que cifra la semilla: no implementado; esos datos están **en claro** en la BD local. Sí está hecho: no se loguean cuerpos y el diagnóstico no sale en el GET.
- **Simulador del SPT y prueba de contrato:** no implementados.
- **Prueba de carga de POST /reembolsos:** no se ejecutó (k6, D-34); no tengo una medición del p95. El diseño es O(1) por solicitud, pero no lo puedo afirmar con un número.
- Prueba automática de concurrencia con Postgres real (Testcontainers): necesita aprobar dependencias nuevas y Docker en `./gradlew test`; la cubrí con diseño (DISENO §9.3) y una prueba manual de 10 solicitudes en paralelo (D-33).
- Umbral de cobertura con JaCoCo: no aporta al criterio de completitud dentro del tiempo.
- Endpoint de reconsideración: el enunciado pide documentarlo, no implementarlo (GUIA-EXTENSION.md).
- Expiración de claves de idempotencia y rotación de la clave de cifrado: diseñadas (prefijo `v1:`), no implementadas.
- Retención o revisión manual de pagos (como la revisión de POL-C-0412 del incidente): requeriría un estado `RETENIDO` en el outbox.

## Si tuviera más tiempo

En este orden (de mayor a menor riesgo):

1. **Outbox + envío al SPT:** `PagoUseCase` con `@Scheduled` reactivo, reclamo con `SKIP LOCKED` y lease de 60 s, backoff, estados `PENDIENTE → VERIFICAR → ENVIADA / FALLIDA`, sin enviar fuera de horario.
2. **GET antes de reenviar:** tras 503 o timeout, `GET /spt/v1/ordenes-pago?referenciaCliente=RB0009`; si la orden existe → `ENVIADA` sin nuevo POST.
3. **5 rps global:** `UPDATE` atómico sobre la fila de `control_envio_spt` por segundo, válido para 3 o 6 instancias.
4. **Cifrado** AES-256-GCM en los adapters (`v1:<base64>`, clave en `CIFRADO_CLAVE_V1`) y migración Java V3 para la semilla.
5. **Simulador del SPT** (latencia, 503 antes/después de crear, horario, alarma > 5 rps) y **prueba de contrato** del adapter contra un `HttpServer` del JDK; app y simulador dentro del `docker compose`.
6. **Prueba de carga** con k6 (`constant-arrival-rate` 200/min, 2 min, umbral `p(95)<600`), registrando máquina, número de instancias y estado de la BD.
- `ReembolsoConcurrenciaIT` con Testcontainers: dos solicitudes paralelas de la misma familia y la misma clave en dos "instancias" (dos clientes).
- Consulta de conciliación programada: `SUM(valor_deducible)` y `SUM(valor_reembolsado)` por año póliza vs tablas de acumulados, con alerta.
- Métricas (Micrometer): profundidad del outbox, edad del pendiente más antiguo, tasa de `VERIFICAR`/`FALLIDA`, p95 del POST.
- Rotación de la clave de cifrado (`v2`) con recifrado en segundo plano y blind index si aparece una búsqueda por documento.
- Estado `RETENIDO` en el outbox para que operaciones congele pagos de una póliza en revisión.
- Prueba de carga con 3 instancias detrás de un balanceador y reinicio de una instancia durante la prueba.
