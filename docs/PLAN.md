# Plan de implementación por fases (para `webflux-developer`)

Base: `docs/DISENO.md` (diseño), `CLAUDE.md` (reglas), `DECISIONES.md` (D-xx / S-xx). Cada fase termina compilando (`./gradlew compileJava`) y con sus pruebas en verde (`./gradlew test`). Cada fase requiere aprobación explícita (se recomienda aprobar rangos).

Prioridad: **P0** imprescindible para el criterio de completitud del enunciado · **P1** importante, recortable con explicación en `DECISIONES.md` · **P2** solo si sobra tiempo.

Presupuesto total del enunciado: 120 min (Parte 1: 30, Parte 2: 25, Parte 3: 20, DECISIONES: 12, holgura: ~33 para revisión y commits). Los minutos de cada fase son tiempo de revisión del candidato con la implementación asistida.

| Fase | Parte | Min | Prioridad |
|---|---|---|---|
| 1. Build, configuración, BD, Flyway | 1 | 7 | P0 |
| 2. Dominio | 1 | 5 | P0 |
| 3. Casos de uso + pruebas con la semilla | 1 | 10 | P0 |
| 4. Adapters R2DBC + transacción | 1 | 6 | P0 |
| 5. Entry points, errores, seguridad, README → **fin Parte 1** | 1 | 5 | P0 |
| 6. Outbox + PagoUseCase + adapter SPT + scheduler | 2 | 9 | P0 |
| 7. Simulador SPT + compose completo | 2 | 5 | P0 |
| 8. Cifrado + V3 + higiene de logs | 2 | 6 | P0 |
| 9. Prueba de contrato | 2 | 4 | P0 |
| 10. Prueba de carga k6 | 3 | 4 | P1 (al menos una verificación no funcional es obligatoria) |
| 11. Testcontainers (concurrencia) + JaCoCo | — | — | P2 |

---

## Fase 1 — Build, configuración, BD y Flyway (P0)

**Entregables**
- `build.gradle`: agregar MapStruct 1.6.3 + `lombok-mapstruct-binding` 0.2.0 (orden de `annotationProcessor`: Lombok, MapStruct, binding; también en `testAnnotationProcessor`), `testImplementation 'io.projectreactor:reactor-test'` (inofensivo si ya llega transitivo).
- `src/main/resources/application.yml` (DISENO §10.4); borrar `application.properties`.
- `src/main/resources/db/migration/V1__esquema.sql`, `V2__datos_semilla.sql` (DISENO §2).
- `docker-compose.yml` inicial solo con `postgres:17` (puerto host `${DB_HOST_PORT:-5433}`, healthcheck `pg_isready`), `.env.example`, `.env` en `.gitignore`.
- `ReembolsosApplicationTests`: eliminar (necesita BD) — se reemplaza en Fase 11 si se aprueba Testcontainers. Registrar en DECISIONES.
- `@EnableScheduling` en `ReembolsosApplication`.

**Criterios de aceptación**
- `./gradlew compileJava` OK.
- Con `docker compose up -d postgres` y `bootRun`, Flyway aplica V1 y V2 (log) y `SELECT count(*)` da 4 / 8 / 8.

**Pruebas**: ninguna nueva (validación manual del arranque).

## Fase 2 — Dominio (P0)

**Archivos** (`domain/model/...`): `poliza/{Poliza, TipoPoliza, AnioPoliza}`, `asegurado/{Asegurado, EstadoAsegurado, DatosPago, gateway/AseguradoGateway}`, `reembolso/{Reembolso, TipoGasto, EstadoReembolso, MotivoRechazo, EstadoPago, gateway/{ReembolsoGateway, TransaccionGateway}}`, `acumulado/{AcumuladoDeducible, AcumuladoAsegurado, AmbitoDeducible, ClaveDeducible, ResumenAcumulado, gateway/AcumuladoGateway}`, `pago/{PagoPendiente, EstadoEnvio, OrdenPago, ResultadoEnvio, HorarioSpt, gateway/{PagoPendienteGateway, PagoConsumerGateway}}`, `exception/{CampoObligatorioException, CampoInvalidoException, RecursoNoEncontradoException, RecursoDuplicadoException, ClaveIdempotenciaReutilizadaException, RestriccionUnicaException}`.

**Criterios**: sin imports de Spring/R2DBC/Jackson/MapStruct en `domain`; `@ToString.Exclude` en documento, cuenta, diagnóstico y nombre; firmas de gateways = DISENO §10.1.

**Pruebas**
- `AnioPolizaTest` / `PolizaTest`: POL-101 (2026-07-31 → 2025-08-01..2026-07-31; 2026-08-01 → 2026-08-01..2027-07-31), POL-102 (2026-03-03 → 2026-02-15..2027-02-14), POL-900; `hasta` recortado por `fin_vigencia`; `cubre` incluye ambos extremos.
- `ClaveDeducibleTest`: FAMILIAR → (POLIZA, POL-101); COLECTIVA → (ASEGURADO, ASE-07).

## Fase 3 — Casos de uso + pruebas con los casos de la semilla (P0)

**Archivos**: `domain/usecase/reembolso/ReembolsoUseCase`, `domain/usecase/acumulado/AcumuladoUseCase`; `application/UsecaseConfig` (beans + `Clock` en `America/Bogota`).

**Criterios**: flujo exacto de DISENO §3.4 y §3.5; `Mono.defer` en cada llamada encadenada; ningún gateway llamado si falla una validación previa.

**Pruebas** (`ReembolsoUseCaseTest`, Mockito + StepVerifier, `Clock` fijo; acumulados mockeados con los valores de la semilla):

| # | Regla | Caso | Esperado |
|---|---|---|---|
| 1 | Asegurado no activo | ASE-05 (RETIRADO) | RECHAZADO `ASEGURADO_NO_ACTIVO`, 0/0, `NO_APLICA`; `verifyNoInteractions(acumuladoGateway, pagoPendienteGateway)` |
| 2 | Fuera de vigencia | ASE-06 (POL-103 fin 2026-04-30), atención 2026-05-15, hoy 2026-06-01 | RECHAZADO `FUERA_DE_VIGENCIA` |
| 3 | Vigencia incluye el fin aunque se solicite después | ASE-06, atención 2026-04-30, hoy 2026-06-15 | APROBADO, año 2025-05-01 |
| 4 | Fuera de plazo (RB-0004) | ASE-02, atención 2026-06-01, hoy 2026-10-05 | RECHAZADO `FUERA_DE_PLAZO` |
| 5 | Plazo, borde | día 90 / día 91 | APROBADO / RECHAZADO |
| 6 | Deducible parcial + % (RB-0001) | POL-101 año 2025-08-01 con consumido 280.000, factura 320.000 | deducible 120.000, reembolsado 160.000, `PENDIENTE`, outbox registrado |
| 7 | Deducible cubre todo (RB-0002) | consumido 0, factura 250.000 | 250.000 / 0, `NO_APLICA`, **sin** outbox |
| 8 | Familiar por póliza | ASE-03, POL-101 año 2026-08-01 con consumido 350.000 (RB-0002 + RB-0003), factura 200.000 | 50.000 / 120.000 |
| 9 | **Regresión INC-8830**: colectiva por asegurado | ASE-08 con su propio consumido 0 (ASE-07 ya consumió 250.000), factura 180.000 | 180.000 / **0** (nunca 162.000) |
| 10 | Colectiva 90 % (RB-0007) | ASE-07, consumido 0, factura 400.000 | 250.000 / 135.000 |
| 11 | Tope (RB-0005 + nueva) | ASE-04: RB-0005 → 600.000 / 11.900.000; luego factura 1.000.000 con reembolsado 11.900.000 | 0 / **100.000** (saldo del tope) |
| 12 | Truncamiento | factura 100.001, 70 %, deducible agotado | 70.000 |
| 13 | Obligatorios / inválidos | todos vacíos; valor 0; fecha futura; CIE-10 inválido | 400 con **todos** los campos; sin llamadas a gateways |
| 14 | Asegurado inexistente | ASE-99 | `RecursoNoEncontradoException` |
| 15 | Idempotencia, misma huella | clave existente | devuelve el existente; `verify(acumuladoGateway, never())` |
| 16 | Idempotencia, otra huella | clave existente, valor distinto | `ClaveIdempotenciaReutilizadaException` |
| 17 | Carrera de idempotencia | `registrarReembolso` → `RestriccionUnicaException`, relectura encuentra la clave | respuesta idempotente |
| 18 | Factura duplicada | `RestriccionUnicaException`, relectura no encuentra la clave | `RecursoDuplicadoException` |
| 19 | Orden de bloqueo | aprobado | `InOrder`: `bloquearDeducible` antes que `bloquearAcumuladoAsegurado` |

`AcumuladoUseCaseTest`: ASE-03 en 2026-11-20 → deducibleConsumido 350.000 (de la póliza), reembolsadoAnio 0, saldoTope 20.000.000; ASE-04 → saldo 100.000; sin filas → ceros; fecha fuera de vigencia → 400; asegurado inexistente → 404.

## Fase 4 — Adapters R2DBC y transacción (P0)

**Archivos**: `reactive_repository/asegurado_r2dbc/{AseguradoAdapter, AseguradoRow}` (DatabaseClient, JOIN con póliza; `consultarDatosPago` descifra — en esta fase sin cifrado, se conecta en Fase 8), `reembolso_r2dbc/{ReembolsoEntity, ReembolsoRepository, ReembolsoTransformerRepository, ReembolsoAdapter, TransaccionAdapter}` (`R2dbcEntityTemplate.insert`, `nextval`, traducción `DataIntegrityViolationException → RestriccionUnicaException`), `acumulado_r2dbc/AcumuladoAdapter` (SQL de DISENO §3.3), `pago_r2dbc/PagoPendienteAdapter` (solo `registrarPagoPendiente` en esta fase). `TransformerConfig`.

**Criterios**: SQL exactamente como DISENO §3.3; nunca `save` con id asignado; `TransaccionAdapter` = `TransactionalOperator.transactional(Mono.defer(supplier))`.

**Pruebas**: `ReembolsoAdapterTest` (traducción de la violación única; mapeo entity ↔ dominio con transformer real), `ReembolsoTransformerRepositoryTest`. El SQL de bloqueo se valida en la verificación manual (y en Fase 11 con Testcontainers).

## Fase 5 — Entry points, errores, seguridad, README (P0) → fin de la Parte 1

**Archivos**: `reactive_web/reembolso/{ReembolsoController, SolicitudReembolsoDTO, ReembolsoDTO, ReembolsoTransformer}`, `reactive_web/acumulado/{AcumuladoController, AcumuladoDTO, AcumuladoTransformer}`, `reactive_web/exception/{GlobalExceptionHandler, ErrorResponse}`, `reactive_web/security/{SecurityConfig, TokenServicioAuthenticationConverter, TokenServicioAuthenticationManager, SecurityErrorHandler}`, `README.md`.

**Criterios**
- `POST /reembolsos` lee `Idempotency-Key` como `@RequestHeader` String (validado en el caso de uso como UUID → 400), responde 201 `{id, estado, motivoRechazo, valorDeducible, valorReembolsado, estadoPago}`.
- `GET /reembolsos/{id}` 200 con todos los campos menos `diagnosticoCie10`; incluye `estadoPago`, `ordenPago` (nullable).
- `GET /asegurados/{aseguradoId}/acumulados?fecha=` 200 con los 8 campos del contrato.
- Token por `Authorization: Bearer`, comparación con `MessageDigest.isEqual`; `denyAll` para lo no declarado; 401 con `ErrorResponse`.
- `GlobalExceptionHandler` no incluye el mensaje de `ServerWebInputException` en la respuesta ni en el log (solo la ruta).
- README: requisitos, `docker compose up -d --build`, `./gradlew test`, ejemplos `curl` (con token y clave), variables de entorno.

**Pruebas**: `ReembolsoControllerTest`, `AcumuladoControllerTest` (WebTestClient `bindToController` + handler: 201, 400 JSON inválido, 400 `valorFactura: 1500.5`, 400 enum inválido, 404, 409, 422), `GlobalExceptionHandlerTest`, `SecurityConfigTest` (`@WebFluxTest`: sin token 401, token malo 401, token bueno pasa, ruta no declarada 401/403), `ReembolsoTransformerTest`.

**Verificación manual (con aprobación)**: `bootRun` + `curl` de un aprobado (ASE-03), un rechazado (ASE-05), reintento con la misma clave (mismo id), misma clave con otro valor (422), `GET` de acumulados. Informar ids creados. **Registrar hora "Fin de la Parte 1" en DECISIONES.md.**

## Fase 6 — Outbox, PagoUseCase, adapter SPT, scheduler (P0)

**Archivos**: `domain/usecase/pago/PagoUseCase` (`enviarPagosPendientes`: horario → cupo → reclamo → por fila POST o GET → transición), `pago_r2dbc/PagoPendienteAdapter` completo (cupo, reclamo `SKIP LOCKED`, `registrarEnvioConfirmado` en transacción, `reprogramar`, `marcarFallido`), `reactive_web/base/Consumer`, `reactive_web/pago/{SptConsumerAdapter, SptOrdenPagoRequest, SptOrdenPagoResponse, SptProperties}`, `entry_points/scheduler/pago/PagoScheduler` (`@Scheduled(fixedDelayString = "${spt.intervalo-envio}")` que devuelve `Mono<Void>`, con `onErrorResume` + `log.error` para que un fallo no detenga el ciclo).

**Criterios**: máquina de estados de DISENO §5.2; inicios espaciados 200 ms; timeout 10 s; sin reintentos en el adapter; `referenciaCliente` sin guion; `concepto` sin datos sensibles; logs con `reembolsoId` y estado, nunca documento/cuenta/`X-Api-Key`.

**Pruebas**: `PagoUseCaseTest` (una por transición: 201, 409, 400, 503 `FUERA_DE_HORARIO` sin contar intento, ambiguo → VERIFICAR, VERIFICAR con orden → ENVIADA, VERIFICAR vacío → PENDIENTE, máximo de intentos → FALLIDA, fuera de horario no reclama, sin cupo no reclama), `SptConsumerAdapterTest` (HttpServer JDK: estados → `ResultadoEnvio`, timeout con adapter de timeout corto).

## Fase 7 — Simulador SPT y compose completo (P0)

**Entregables**: `settings.gradle` con `include 'spt-simulador'`; `spt-simulador/build.gradle` (Boot 4.2 WebFlux, Java 17); `spt-simulador/src/main/java/co/condorsal/sptsimulador/{SptSimuladorApplication, OrdenPagoController, AlmacenOrdenes, ConfiguracionSimulador}` (DISENO §7); `Dockerfile` multi-etapa con `ARG MODULO` (o `spt-simulador/Dockerfile`); `docker-compose.yml` con `postgres`, `spt-simulador`, `app` y `depends_on: service_healthy`; `.dockerignore`.

**Criterios**: `docker compose up -d --build` levanta todo con un comando; un reembolso aprobado pasa a `ENVIADA` en el `GET` en pocos segundos (en horario o con `SIM_HORARIO_ACTIVO=false` y la ventana de la app ampliada por env para la demo).

**Pruebas**: `OrdenPagoControllerTest` del simulador (400 con lista de errores, 409 con `ordenId` original, 401 sin llave). Manual: `SIM_PROB_503_TRAS_CREAR=0.5` → ninguna referencia con dos órdenes (`GET /spt/admin/estadisticas` si existe, o `GET ?referenciaCliente`).

## Fase 8 — Cifrado, V3 y logs (P0)

**Archivos**: `reactive_repository/cifrado/{CifradorAesGcm, V3__CifrarDatosSemilla}`; conectar cifrado en `AseguradoAdapter.consultarDatosPago` (descifrar) y `ReembolsoAdapter` (cifrar diagnóstico); `spring.flyway.group: true`.

**Criterios**: en BD, `numero_documento`, `numero_cuenta` y `diagnostico_cie10` empiezan por `v1:`; la clave solo viene de `CIFRADO_CLAVE_V1` (sin valor por defecto en `application.yml`).

**Pruebas**: `CifradorAesGcmTest` (ida y vuelta, dos cifrados del mismo valor difieren, texto alterado → error, prefijo de versión), prueba de logs con `CapturedOutput` en `ReembolsoControllerTest` o `GlobalExceptionHandlerTest` (documento, cuenta y CIE-10 enviados no aparecen en la salida), prueba de `toString()` de `Reembolso`, `DatosPago` y `SptOrdenPagoRequest`.

## Fase 9 — Prueba de contrato (P0)

**Archivo**: `src/test/java/co/condorsal/reembolsos/infraestructure/driven_adapters/reactive_web/pago/SptConsumerAdapterContratoTest.java` (DISENO §8).

**Criterios**: verifica método, ruta, encabezados, campos exactos, formato de `referenciaCliente`, `valor`, `concepto`, ausencia de datos que el SPT no necesita, y las 7 respuestas del contrato.

## Fase 10 — Prueba de carga ligera (P1)

**Entregables**: `carga/post-reembolsos.js` (k6, ejecutor `constant-arrival-rate` 200/min durante 2 min, `Idempotency-Key` y factura únicas por iteración, asegurados ACTIVO de la semilla rotando, umbral `p(95)<600`); comando en README: `docker run --rm -i --network reembolsos_default grafana/k6 run - < carga/post-reembolsos.js`. Registrar en DECISIONES/README: resultado (p50, p95, p99, errores), máquina, número de instancias (1), Postgres en Docker local.

**Recorte**: si no hay tiempo, un presupuesto medido con 50 `curl` secuenciales y `time` (el enunciado acepta "presupuesto de rendimiento medido").

## Fase 11 — Testcontainers y JaCoCo (P2, requiere aprobación de dependencias)

- `testImplementation 'org.springframework.boot:spring-boot-testcontainers'`, `testImplementation 'org.testcontainers:testcontainers-postgresql'` (nombre de Testcontainers 2.x; verificar con `dependencyInsight`), `testImplementation 'org.testcontainers:testcontainers-junit-jupiter'`.
- `ReembolsoConcurrenciaIT`: escenarios A y C de DISENO §9.3 con dos solicitudes paralelas (`Mono.zip`) contra Postgres real; verificar un solo reembolso por clave y deducible total ≤ anual.
- JaCoCo ≥ 80 % (líneas y ramas) excluyendo `*Application`, simulador y configuración.

## Qué recortar si falta tiempo (en este orden)

1. Fase 11 completa (documentar en "Si tuviera más tiempo").
2. Endpoints `admin` del simulador (dejar solo variables de entorno).
3. k6 → presupuesto medido con `curl` (Fase 10).
4. Estado `VERIFICAR` del outbox → **no recortar** (evita doble pago después de 24 h); si de verdad no hay tiempo, mantener solo `PENDIENTE`/`ENVIADA`/`FALLIDA` y documentar el riesgo en RIESGOS.md con probabilidad alta.
5. Nunca recortar: acumulados persistidos con bloqueo, idempotencia persistente, outbox, cifrado de los 3 campos, prueba de contrato, pruebas de reglas con la semilla.

## Parte 3 (no la implementa `webflux-developer`; la redacta el candidato con `docs/DISENO.md` §9 como base)

- `INCIDENTE.md`: cronología (§9.1), hipótesis descartadas con evidencia, causa raíz, impacto (INC-8830, INC-8834, 5xx hasta 21 %, exposición de datos), cambios de la solución (§9.2).
- `RIESGOS.md`: tabla de DISENO §12 ampliada con probabilidad / impacto / mitigación.
- `GUIA-EXTENSION.md`: `POST /reembolsos/{id}/reconsideracion` paso a paso por capa (modelo, gateway, caso de uso, adapter, DTO/controller, `SecurityConfig`, `GlobalExceptionHandler`, migración `V4__`, pruebas), con el orden de validaciones y las reglas de idempotencia y acumulados que debe respetar.
